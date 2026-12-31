package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 施工單材料行（单价按提交时材料主数据快照）。 */
@Getter
@Setter
@TableName("worksheet_material")
public class WorksheetMaterialRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID worksheetId;
    private UUID materialId;
    private BigDecimal qty;
    private String unit;
    private BigDecimal unitPriceSnapshot;
    private BigDecimal amount;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;

    // 联表只读字段
    private transient String materialName;
    private transient String materialCode;
}
