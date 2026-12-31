package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 派工（1 泵車 + 1 機手；booking 为时段唯一真源）。 */
@Getter
@Setter
@TableName("assignment")
public class AssignmentRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID orderId;
    private UUID requirementId;
    private UUID operatorId;
    private UUID pumpId;
    private UUID pumpBookingId;
    private UUID operatorBookingId;
    private Integer bufferBeforeMin;
    private Integer bufferAfterMin;
    private LocalDate workDate;
    private String status;
    private String overrideFlags;
    private String overrideReason;
    private UUID assignedBy;
    private UUID deptId;
    private UUID ownerDeptId;
    private Integer seqNo;
    private Boolean isRelay;
    /** 实质变更计数（泵/機手/时段变更时 +1），用于 T17a 重提校验。 */
    private Integer revision;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;

    // 联表只读字段
    private transient String orderNo;
    private transient String pumpNo;
    private transient String operatorName;
    private transient OffsetDateTime workStartAt;
    private transient OffsetDateTime workEndAt;
}
