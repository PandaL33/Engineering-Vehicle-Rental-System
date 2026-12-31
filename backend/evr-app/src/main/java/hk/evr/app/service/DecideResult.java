package hk.evr.app.service;

import hk.evr.domain.workflow.ApprovalCounts;

import java.util.UUID;

/** 一次审批推进的结果（§6.2）。{@code needsEscalation=true} 时调用方需在事务提交后升级。 */
public final class DecideResult {

    private final UUID instanceId;
    private final UUID orderId;
    private final String nodeCode;
    private final String mode;
    private final String status;
    private final ApprovalCounts counts;
    private final boolean needsEscalation;

    public DecideResult(UUID instanceId, UUID orderId, String nodeCode, String mode, String status,
                        ApprovalCounts counts, boolean needsEscalation) {
        this.instanceId = instanceId;
        this.orderId = orderId;
        this.nodeCode = nodeCode;
        this.mode = mode;
        this.status = status;
        this.counts = counts;
        this.needsEscalation = needsEscalation;
    }

    public UUID instanceId() {
        return instanceId;
    }

    public UUID orderId() {
        return orderId;
    }

    public String nodeCode() {
        return nodeCode;
    }

    public String mode() {
        return mode;
    }

    public String status() {
        return status;
    }

    public ApprovalCounts counts() {
        return counts;
    }

    public boolean needsEscalation() {
        return needsEscalation;
    }
}
