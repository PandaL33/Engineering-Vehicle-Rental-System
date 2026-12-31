package hk.evr.app.service;

import hk.evr.domain.workflow.ApprovalCounts;

import java.util.UUID;

/**
 * 缺签升级请求（NB-02）：主事务只负责把审批落库，升级在事务提交后由独立事务完成，
 * 两者不可能同时丢失，也不会因同事务回滚而"审批被吞"。
 */
public final class EscalationRequested {

    private final UUID instanceId;
    private final ApprovalCounts counts;
    private final UUID actor;

    public EscalationRequested(UUID instanceId, ApprovalCounts counts, UUID actor) {
        this.instanceId = instanceId;
        this.counts = counts;
        this.actor = actor;
    }

    public UUID instanceId() {
        return instanceId;
    }

    public ApprovalCounts counts() {
        return counts;
    }

    public UUID actor() {
        return actor;
    }
}
