package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 泵車状态流水（F-602 状态变更留痕）。 */
@Getter
@Setter
@TableName("pump_status_log")
public class PumpStatusLogRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID pumpId;
    private String fromStatus;
    private String toStatus;
    private String eventType;
    private String reason;
    private String refType;
    private UUID refId;
    private UUID changedBy;
    private OffsetDateTime changedAt;
}
