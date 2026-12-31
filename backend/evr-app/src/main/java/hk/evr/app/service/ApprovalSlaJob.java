package hk.evr.app.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 审批 SLA 扫描（M-21）：DB 扫描 {@code sla_due_at < now()}，不依赖 Redis 延时队列单点。
 * 超时任务置 EXPIRED 后按 B-05 唯一口径判定是否升级（见 {@link ApprovalService#scanOverdue()}）。
 */
@Component
@ConditionalOnProperty(name = "evr.approval.sla-scan-enabled", havingValue = "true", matchIfMissing = true)
public class ApprovalSlaJob {

    private static final Logger log = LoggerFactory.getLogger(ApprovalSlaJob.class);

    private final ApprovalService approvalService;

    public ApprovalSlaJob(ApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    @Scheduled(initialDelayString = "${evr.approval.sla-scan-initial-delay-ms:60000}",
            fixedDelayString = "${evr.approval.sla-scan-interval-ms:60000}")
    public void scan() {
        try {
            int affected = approvalService.scanOverdue();
            if (affected > 0) {
                log.info("審批 SLA 掃描：{} 個實例出現超時任務", affected);
            }
        } catch (RuntimeException e) {
            log.warn("審批 SLA 掃描失敗，將於下個週期重試：{}", e.getMessage());
        }
    }
}
