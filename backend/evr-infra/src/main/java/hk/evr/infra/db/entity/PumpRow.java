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

/** 泵車（NI-07：只有 admin_status 可写，空闲/作业由视图派生）。 */
@Getter
@Setter
@TableName("pump")
public class PumpRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String pumpNo;
    private UUID modelId;
    private String plateNo;
    private String ownerType;
    private String supplierName;
    private BigDecimal rentCost;
    private String adminStatus;
    private UUID currentSiteId;
    private BigDecimal odometer;
    private BigDecimal chassisHeight;
    private LocalDate inspectionExpiry;
    private LocalDate insuranceExpiry;
    private UUID deptId;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;

    // 联表只读字段（不入库）
    private transient String modelName;
    private transient String sizeClass;
    private transient BigDecimal modelFootprintL;
    private transient BigDecimal modelFootprintW;
    private transient BigDecimal modelChassisHeight;
}
