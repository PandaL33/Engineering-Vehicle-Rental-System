package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 订单状态迁移流水（append-only，AC-23）。 */
@Getter
@Setter
@TableName("order_state_transition")
public class OrderStateTransitionRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID orderId;
    private String fromStatus;
    private String toStatus;
    private String actionCode;
    private UUID actorId;
    private String actorDept;
    private String reason;
    private String payload;
    private String requestId;
    private OffsetDateTime createdAt;
}
