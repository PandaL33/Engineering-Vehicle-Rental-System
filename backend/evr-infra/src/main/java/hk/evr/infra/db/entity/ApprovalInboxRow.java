package hk.evr.infra.db.entity;

import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 待办/实例明细行（approval_task 与实例、订单的连接视图）。 */
@Getter
@Setter
public class ApprovalInboxRow {

    private UUID id;
    private UUID instanceId;
    private UUID orderId;
    private String orderNo;
    private String nodeCode;
    private String deptCode;
    private UUID assigneeId;
    private UUID originalAssigneeId;
    private String status;
    private Boolean isProxy;
    private String proxyReason;
    private OffsetDateTime slaDueAt;
    private OffsetDateTime decidedAt;
    private String decisionNote;
    private OffsetDateTime createdAt;
    private String mode;
    private String instanceStatus;
    private Integer roundNo;
    private Integer expectedTaskCount;
}
