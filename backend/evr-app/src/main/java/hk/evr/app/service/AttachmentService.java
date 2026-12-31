package hk.evr.app.service;

import hk.evr.app.api.dto.WorksheetDtos;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.AttachmentRow;
import hk.evr.infra.repository.AttachmentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 附件服务（§3.6 移动端拍照上传）。
 *
 * <p>流程：`presign`（服务端签发 fileKey）→ `upload`（校验 MIME/大小/魔法数、去 EXIF、算 sha256）
 * → `bindToWorksheet`（一次性绑定）。本地磁盘适配器，后续切换 MinIO 只改本类。
 *
 * <p>安全口径：只接受 JPEG/PNG；EXIF（含 GPS）在上传时剥离，原件不落盘；
 * 绑定校验上传人身份，已绑定到其他单据的附件一律 409。
 */
@Service
public class AttachmentService {

    static final long MAX_SIZE = 10L * 1024 * 1024;

    private final AttachmentRepository attachments;
    private final Path root;

    public AttachmentService(AttachmentRepository attachments,
                             @Value("${evr.files.root:${java.io.tmpdir}/evr-files}") String rootDir) {
        this.attachments = attachments;
        this.root = Paths.get(rootDir);
    }

    /** 签发上传凭证：fileKey 由服务端生成，客户端不可指定路径。 */
    @Transactional
    public WorksheetDtos.PresignResponse presign(WorksheetDtos.PresignRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        String mime = req.getMime();
        if (mime == null || !(mime.equals("image/jpeg") || mime.equals("image/png"))) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "mime", "僅支援 JPEG/PNG 照片");
        }
        if (req.getSize() <= 0 || req.getSize() > MAX_SIZE) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "size", "照片大小需在 1B–10MB 之間");
        }
        String fileKey = "worksheets/" + UUID.randomUUID();
        AttachmentRow row = attachments.register(fileKey, mime, req.getSize(), ctx.userId(), ctx.deptId());
        WorksheetDtos.PresignResponse response = new WorksheetDtos.PresignResponse();
        response.setFileId(row.getId().toString());
        response.setFileKey(fileKey);
        response.setUploadUrl("/api/v1/files/" + row.getId() + "/content");
        return response;
    }

    /** 上传内容：校验魔法数与大小，剥离 EXIF 后落盘，回写 sha256。 */
    @Transactional
    public AttachmentRow upload(UUID fileId, byte[] bytes) {
        ScopeContext ctx = ScopeContextHolder.require();
        AttachmentRow row = attachments.findRaw(fileId);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!ctx.isAdmin() && !ctx.userId().equals(row.getUploadedBy())) {
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_SIZE) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "file", "照片內容為空或超過 10MB");
        }
        if (!magicMatches(row.getMime(), bytes)) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "file", "檔案內容與宣告類型不符");
        }
        byte[] cleaned = row.getMime().equals("image/jpeg") ? stripJpegExif(bytes) : stripPngExif(bytes);
        boolean stripped = cleaned.length != bytes.length;
        String sha256 = sha256(cleaned);
        Path target = root.resolve(row.getFileKey());
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, cleaned);
        } catch (IOException e) {
            throw new BizException(ErrorCode.SYS_500_INTERNAL, "照片寫入失敗");
        }
        attachments.saveContent(fileId, sha256, row.getFileKey(), cleaned.length, stripped, true, ctx.userId());
        return attachments.findRaw(fileId);
    }

    public AttachmentRow get(UUID fileId) {
        return attachments.get(fileId);
    }

    public byte[] content(UUID fileId) {
        AttachmentRow row = attachments.get(fileId);
        if (row.getStoragePath() == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        try {
            return Files.readAllBytes(root.resolve(row.getStoragePath()));
        } catch (IOException e) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
    }

    /**
     * 一次性绑定到施工單：重复绑定本单幂等跳过，绑定他单 409。
     *
     * @return 本次新绑定的附件 id（按入参顺序）
     */
    @Transactional
    public List<UUID> bindToWorksheet(UUID worksheetId, List<String> attachmentIds, UUID ownerDeptId) {
        ScopeContext ctx = ScopeContextHolder.require();
        List<UUID> bound = new ArrayList<>();
        if (attachmentIds == null) {
            return bound;
        }
        for (String raw : attachmentIds) {
            UUID fileId = parseUuid(raw, "attachmentIds");
            AttachmentRow row = attachments.findRaw(fileId);
            if (row == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            if (!ctx.isAdmin() && !ctx.userId().equals(row.getUploadedBy())) {
                throw BizException.of(ErrorCode.SEC_SCOPE_DENIED, "attachment", "只能綁定本人上傳的照片");
            }
            if (row.getStoragePath() == null) {
                throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "attachmentIds", "照片尚未上傳內容：" + fileId);
            }
            if (row.getOwnerType() != null) {
                if ("WORKSHEET".equals(row.getOwnerType()) && worksheetId.equals(row.getOwnerId())) {
                    continue;
                }
                throw BizException.of(ErrorCode.BIZ_409_DUPLICATE, "attachmentIds",
                        "照片已綁定其他單據：" + fileId);
            }
            if (attachments.bind(fileId, "WORKSHEET", worksheetId, ownerDeptId, ctx.userId())) {
                bound.add(fileId);
            }
        }
        return bound;
    }

    public int countPhotos(UUID worksheetId) {
        return attachments.countByOwner("WORKSHEET", worksheetId);
    }

    /** 销售签名附件绑定到 Invoice（一次性，重复绑定本单幂等）。 */
    @Transactional
    public AttachmentRow bindToInvoice(UUID invoiceId, String fileIdValue, UUID ownerDeptId) {
        ScopeContext ctx = ScopeContextHolder.require();
        UUID fileId = parseUuid(fileIdValue, "fileId");
        AttachmentRow row = attachments.findRaw(fileId);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!ctx.isAdmin() && !ctx.userId().equals(row.getUploadedBy())) {
            throw BizException.of(ErrorCode.SEC_SCOPE_DENIED, "fileId", "只能使用本人上傳的簽名文件");
        }
        if (row.getStoragePath() == null) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "fileId", "簽名文件尚未上傳內容");
        }
        if (row.getOwnerType() != null) {
            if ("INVOICE".equals(row.getOwnerType()) && invoiceId.equals(row.getOwnerId())) {
                return row;
            }
            throw BizException.of(ErrorCode.BIZ_409_DUPLICATE, "fileId", "該文件已綁定其他單據");
        }
        attachments.bind(fileId, "INVOICE", invoiceId, ownerDeptId, ctx.userId());
        return attachments.findRaw(fileId);
    }

    public List<AttachmentRow> photos(UUID worksheetId) {
        return attachments.byOwner("WORKSHEET", worksheetId);
    }

    public String sha256Of(UUID fileId) {
        AttachmentRow row = attachments.findRaw(fileId);
        return row == null ? null : row.getSha256();
    }

    // ---------------- 内部：类型校验与 EXIF 剥离 ----------------

    private boolean magicMatches(String mime, byte[] bytes) {
        if (bytes.length < 4) {
            return false;
        }
        if ("image/jpeg".equals(mime)) {
            return (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
        }
        return (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47;
    }

    /** JPEG：跳过 APP1（EXIF）段，其余原样拼接；遇到 SOS 后剩余为熵编码数据，整体拷贝。 */
    static byte[] stripJpegExif(byte[] bytes) {
        if (bytes.length < 4 || (bytes[0] & 0xFF) != 0xFF || (bytes[1] & 0xFF) != 0xD8) {
            return bytes;
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(bytes.length);
        out.write(bytes[0]);
        out.write(bytes[1]);
        int i = 2;
        while (i + 3 < bytes.length) {
            if ((bytes[i] & 0xFF) != 0xFF) {
                break;
            }
            int marker = bytes[i + 1] & 0xFF;
            if (marker == 0xDA) {
                // SOS：起始段之后全部是压缩数据，直接拷贝到结尾
                out.write(bytes, i, bytes.length - i);
                return out.toByteArray();
            }
            if (marker == 0xD8 || (marker >= 0xD0 && marker <= 0xD9)) {
                out.write(bytes[i]);
                out.write(bytes[i + 1]);
                i += 2;
                continue;
            }
            int length = ((bytes[i + 2] & 0xFF) << 8) | (bytes[i + 3] & 0xFF);
            int end = i + 2 + length;
            if (length < 2 || end > bytes.length) {
                break;
            }
            boolean app1 = marker == 0xE1;
            if (!app1) {
                out.write(bytes, i, end - i);
            }
            i = end;
        }
        if (i < bytes.length) {
            out.write(bytes, i, bytes.length - i);
        }
        return out.toByteArray();
    }

    /** PNG：移除 eXIf 块（长度+类型+数据+CRC 整体丢弃），其余块原样保留。 */
    static byte[] stripPngExif(byte[] bytes) {
        if (bytes.length < 8 || (bytes[0] & 0xFF) != 0x89 || bytes[1] != 0x50) {
            return bytes;
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(bytes.length);
        out.write(bytes, 0, 8);
        int i = 8;
        while (i + 8 <= bytes.length) {
            int length = ((bytes[i] & 0xFF) << 24) | ((bytes[i + 1] & 0xFF) << 16)
                    | ((bytes[i + 2] & 0xFF) << 8) | (bytes[i + 3] & 0xFF);
            String type = new String(bytes, i + 4, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int end = i + 12 + length;
            if (length < 0 || end > bytes.length) {
                break;
            }
            if (!"eXIf".equals(type)) {
                out.write(bytes, i, end - i);
            }
            i = end;
        }
        if (i < bytes.length) {
            out.write(bytes, i, bytes.length - i);
        }
        return out.toByteArray();
    }

    private String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes);
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, field, "標識格式不正確：" + value);
        }
    }
}
