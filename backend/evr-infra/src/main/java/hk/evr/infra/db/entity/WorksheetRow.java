package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 施工單（一单一机一张，三步 DRAFT→PENDING→APPROVED）。 */
@Getter
@Setter
@TableName("worksheet")
public class WorksheetRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String sheetNo;
    private UUID orderId;
    private UUID assignmentId;
    private String pumpModelActual;
    private OffsetDateTime checkInAt;
    private OffsetDateTime checkOutAt;
    private BigDecimal workHours;
    private BigDecimal overtimeHours;
    private Boolean isAdjusted;
    private String adjustReason;
    private String source;
    private String reviewStatus;
    private UUID reviewBy;
    private OffsetDateTime reviewAt;
    private String rejectReason;
    private UUID submittedBy;
    private OffsetDateTime submittedAt;
    private UUID deptId;
    private UUID ownerDeptId;
    private UUID clientRequestId;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;

    // 联表只读字段
    private transient String orderNo;
    private transient String customerName;
    private transient String siteName;
    private transient String pumpNo;
    private transient String operatorName;
    private transient java.time.LocalDate workDate;
}
