package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 材料主数据（施工單材料行按 default_price 快照计价）。 */
@Getter
@Setter
@TableName("material")
public class MaterialRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String code;
    private String name;
    private String unit;
    private BigDecimal defaultPrice;
    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    private Boolean isActive;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
