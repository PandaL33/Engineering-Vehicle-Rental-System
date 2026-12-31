package hk.evr.app.api.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 审批中心 DTO（§4.8：待办、决定、恢复、实例详情）。 */
public final class ApprovalDtos {

    private ApprovalDtos() {
    }

    /** 我的待办（F-1503）：含超时标识。 */
    @Getter
    @Setter
    public static class InboxItem {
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
        private OffsetDateTime createdAt;
        private String mode;
        private String instanceStatus;
        private Integer roundNo;
        private Integer expectedTaskCount;
        private boolean overdue;
    }

    @Getter
    @Setter
    public static class TaskView {
        private UUID id;
        private String nodeCode;
        private String deptCode;
        private UUID assigneeId;
        private UUID originalAssigneeId;
        private String status;
        private String decisionNote;
        private OffsetDateTime decidedAt;
        private OffsetDateTime slaDueAt;
        private Boolean isProxy;
        private String proxyReason;
        private boolean overdue;
    }

    /** 审批详情：x/y 会签进度 + 逐部门状态（NI-12：卡住时能指出部门）。 */
    @Getter
    @Setter
    public static class InstanceView {
        private UUID id;
        private UUID orderId;
        private String orderNo;
        private String flowCode;
        private String nodeCode;
        private String mode;
        private String quorum;
        private String status;
        private Integer roundNo;
        private Integer expectedTaskCount;
        private Integer repairCount;
        private OffsetDateTime createdAt;
        private OffsetDateTime completedAt;
        private String rejectReason;
        private int approved;
        private int alive;
        private int expired;
        private int total;
        private List<TaskView> tasks = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class DecideRequest {
        /** 驳回原因必填；通过时可留意见。 */
        private String note;
        /** 代审原因：仅管理者代审时必填（§5.4）。 */
        private String proxyReason;
    }

    @Getter
    @Setter
    public static class ResumeRequest {
        private String reason;
    }
}
