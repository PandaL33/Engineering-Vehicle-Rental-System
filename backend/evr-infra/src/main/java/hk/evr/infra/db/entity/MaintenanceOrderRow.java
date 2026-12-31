package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 维修工单（X-08：建立即锁车 + 写 MAINTENANCE booking）。 */
@Getter
@Setter
@TableName("maintenance_order")
public class MaintenanceOrderRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String moNo;
    private UUID pumpId;
    private String type;
    private String faultDesc;
    private OffsetDateTime plannedStart;
    private OffsetDateTime plannedEnd;
    private OffsetDateTime actualStart;
    private OffsetDateTime actualEnd;
    private String status;
    private String vendor;
    private BigDecimal cost;
    private UUID deptId;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
