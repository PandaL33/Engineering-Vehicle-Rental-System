package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 施工單联次（白/蓝/黄一式三份，可绑定扫描件）。 */
@Getter
@Setter
@TableName("worksheet_copy")
public class WorksheetCopyRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID worksheetId;
    private String copyColor;
    private UUID fileId;
    private String handedTo;
    private OffsetDateTime handedAt;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
