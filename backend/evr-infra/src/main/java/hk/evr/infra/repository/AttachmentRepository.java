package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.AttachmentRow;
import hk.evr.infra.mapper.AttachmentMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** 附件仓储（上传登记、内容回写、一次性绑定）。 */
@Repository
public class AttachmentRepository {

    private final AttachmentMapper mapper;
    private final AuditWriter auditWriter;

    public AttachmentRepository(AttachmentMapper mapper, AuditWriter auditWriter) {
        this.mapper = mapper;
        this.auditWriter = auditWriter;
    }

    public AttachmentRow get(UUID id) {
        AttachmentRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("attachment.read", "attachment", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public AttachmentRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public AttachmentRow register(String fileKey, String mime, long size, UUID uploadedBy, UUID ownerDeptId) {
        AttachmentRow row = new AttachmentRow();
        row.setId(UuidV7.generate());
        row.setFileKey(fileKey);
        row.setMime(mime);
        row.setSize(size);
        row.setUploadedBy(uploadedBy);
        row.setOwnerDeptId(ownerDeptId);
        row.setCreatedBy(uploadedBy);
        row.setUpdatedBy(uploadedBy);
        mapper.insert(row);
        return row;
    }

    public void saveContent(UUID id, String sha256, String storagePath, long size, boolean exifStripped,
                            boolean magicOk, UUID actor) {
        if (mapper.updateContent(id, sha256, storagePath, size, exifStripped, magicOk, actor) != 1) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "file",
                    "附件內容已上傳，不可重複覆寫");
        }
    }

    public boolean bind(UUID id, String ownerType, UUID ownerId, UUID ownerDeptId, UUID actor) {
        return mapper.bind(id, ownerType, ownerId, ownerDeptId, actor) == 1;
    }

    public List<AttachmentRow> byOwner(String ownerType, UUID ownerId) {
        return mapper.byOwner(ownerType, ownerId);
    }

    public int countByOwner(String ownerType, UUID ownerId) {
        return mapper.countByOwner(ownerType, ownerId);
    }
}
