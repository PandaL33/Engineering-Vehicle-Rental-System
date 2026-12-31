package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 地盤（方案 §3.3 site）：候选校验的约束字段全部在此。 */
@Getter
@Setter
@TableName("site")
public class SiteRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String siteNo;
    private String name;
    private UUID customerId;
    private String address;
    private BigDecimal geoLat;
    private BigDecimal geoLng;
    private String supervisorName;
    private String supervisorPhone;
    private LocalTime accessFrom;
    private LocalTime accessTo;
    private Boolean requiresInspection;
    private UUID specifiedPumpModelId;
    private BigDecimal maxFootprintL;
    private BigDecimal maxFootprintW;
    private BigDecimal maxChassisHeight;
    private Integer defaultHoseWorkers;
    private String zone;
    private UUID deptId;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
    private OffsetDateTime deletedAt;
}
