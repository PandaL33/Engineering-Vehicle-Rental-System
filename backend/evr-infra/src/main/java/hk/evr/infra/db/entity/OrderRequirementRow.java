package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 需求行（多日/多车型；window_start_at 为权威时段，B-07）。 */
@Getter
@Setter
@TableName("order_requirement")
public class OrderRequirementRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID orderId;
    private Integer lineNo;
    private LocalDate workDate;
    private LocalTime timeFrom;
    private LocalTime timeTo;
    private OffsetDateTime windowStartAt;
    private OffsetDateTime windowEndAt;
    private UUID pumpModelId;
    private String sizeClass;
    private Integer pumpQty;
    private Integer hoseWorkerQty;
    private Boolean needInspection;
    private String status;
    private String remark;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;

    // 联表只读字段
    private transient String pumpModelName;
}
