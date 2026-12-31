package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 资源占用（§3.10 单一真源）：泵車/機手/维修/休假共用一张表。 */
@Getter
@Setter
@TableName("resource_booking")
public class ResourceBookingRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String resourceType;
    private UUID resourceId;
    /** PG tstzrange 字面量，由 {@code OccupiedRange.toPgRange()} 生成。 */
    private String occupied;
    private String sourceType;
    private UUID sourceId;
    private String status;
    private UUID createdBy;
    private OffsetDateTime createdAt;
}
