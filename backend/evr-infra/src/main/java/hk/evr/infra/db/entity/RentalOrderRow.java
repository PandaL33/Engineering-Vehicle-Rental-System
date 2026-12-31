package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 订单聚合根（方案 §3.5 rental_order）。 */
@Getter
@Setter
@TableName("rental_order")
public class RentalOrderRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String orderNo;
    private UUID customerId;
    private UUID siteId;
    private String supervisorName;
    private String supervisorPhone;
    private String source;
    private String status;
    private Boolean isUrgent;
    private String remark;
    private String rawMessage;
    private String cancelReason;
    private String cancelBy;
    private OffsetDateTime cancelledAt;
    private String holdPrevStatus;
    private Integer rerouteCount;
    private UUID deptId;
    private UUID ownerDeptId;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;

    // 联表只读字段
    private transient String customerName;
    private transient String siteName;
}
