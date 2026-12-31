package hk.evr.app.api.m4;

import hk.evr.app.api.dto.WorksheetDtos;
import hk.evr.app.service.AttachmentService;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.AttachmentRow;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** 文件上传/读取（移动端拍照：预签 → 直传 → 一次性绑定）。 */
@RestController
@RequestMapping("/api/v1/files")
public class FileController {

    private final AttachmentService attachmentService;

    public FileController(AttachmentService attachmentService) {
        this.attachmentService = attachmentService;
    }

    @PostMapping("/presign")
    @RequirePermission(PermCode.ATTACHMENT_UPLOAD)
    @DataScope(resource = Resource.ATTACHMENT, perm = PermCode.ATTACHMENT_UPLOAD)
    public Result<WorksheetDtos.PresignResponse> presign(@RequestBody WorksheetDtos.PresignRequest req) {
        return Result.ok(attachmentService.presign(req), RequestContext.currentRequestId());
    }

    @PostMapping(value = "/{id}/content", consumes = {MediaType.APPLICATION_OCTET_STREAM_VALUE,
            "image/jpeg", "image/png"})
    @RequirePermission(PermCode.ATTACHMENT_UPLOAD)
    @DataScope(resource = Resource.ATTACHMENT, perm = PermCode.ATTACHMENT_UPLOAD)
    public Result<String> upload(@PathVariable String id, @RequestBody byte[] content) {
        AttachmentRow row = attachmentService.upload(UUID.fromString(id), content);
        return Result.ok(row.getSha256(), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}/content")
    @RequirePermission(PermCode.ATTACHMENT_READ)
    @DataScope(resource = Resource.ATTACHMENT, perm = PermCode.ATTACHMENT_READ)
    public ResponseEntity<byte[]> content(@PathVariable String id) {
        UUID fileId = UUID.fromString(id);
        AttachmentRow row = attachmentService.get(fileId);
        byte[] bytes = attachmentService.content(fileId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(row.getMime()))
                .header("Cache-Control", "private, max-age=300")
                .body(bytes);
    }
}
