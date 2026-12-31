package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 附件（移动端拍照上传；一次性绑定到施工單/发票）。 */
@Getter
@Setter
@TableName("attachment")
public class AttachmentRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String fileKey;
    private String mime;
    private Long size;
    private String sha256;
    private String storagePath;
    private UUID uploadedBy;
    private String ownerType;
    private UUID ownerId;
    private UUID ownerDeptId;
    private OffsetDateTime boundAt;
    private Boolean exifStripped;
    private Boolean magicOk;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
