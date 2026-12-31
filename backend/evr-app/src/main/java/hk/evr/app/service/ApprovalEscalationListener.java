package hk.evr.app.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 缺签升级监听器（NB-02）：只在主事务**提交后**触发，保证
 * ① 审批事实已落库（不会被回滚吞掉）；② 升级事务不会与实例行锁互相等待。
 */
@Component
public class ApprovalEscalationListener {

    private final ApprovalService approvalService;

    public ApprovalEscalationListener(ApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onEscalationRequested(EscalationRequested event) {
        approvalService.markEscalated(event.instanceId(), event.counts(), event.actor());
    }
}
