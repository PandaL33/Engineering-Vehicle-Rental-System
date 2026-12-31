package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.domain.workflow.ApprovalCounts;
import hk.evr.infra.db.entity.ApprovalCountsRow;
import hk.evr.infra.db.entity.ApprovalInboxRow;
import hk.evr.infra.db.entity.ApprovalTaskRow;
import hk.evr.infra.mapper.ApprovalTaskMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** 审批任务仓储（§3.8 / §6.2：决定、作废、重派、SLA 扫描）。 */
@Repository
public class ApprovalTaskRepository {

    private final ApprovalTaskMapper mapper;
    private final AuditWriter auditWriter;

    public ApprovalTaskRepository(ApprovalTaskMapper mapper, AuditWriter auditWriter) {
        this.mapper = mapper;
        this.auditWriter = auditWriter;
    }

    public ApprovalTaskRow create(ApprovalTaskRow row) {
        mapper.insert(row);
        return row;
    }

    public ApprovalTaskRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<ApprovalInboxRow> inbox(UUID assignee, int limit) {
        return mapper.inbox(assignee, limit);
    }

    public List<ApprovalInboxRow> byInstance(UUID instanceId) {
        return mapper.byInstance(instanceId);
    }

    public ApprovalCounts counts(UUID instanceId, int expected) {
        ApprovalCountsRow row = mapper.countByInstance(instanceId);
        return new ApprovalCounts(row.getApproved(), row.getAlive(), row.getExpired(), row.getTotal(), expected);
    }

    public boolean decide(UUID id, String status, String note, UUID actor, boolean proxy, String proxyReason,
                          String ip, String device) {
        boolean ok = mapper.decideIfPending(id, status, note, actor, proxy, proxyReason, ip, device) == 1;
        if (ok) {
            auditWriter.ok(proxy ? "approval.decide.proxy" : "approval.decide", "approval_task",
                    id.toString());
        }
        return ok;
    }

    public int voidPendingOf(UUID instanceId) {
        return mapper.voidPendingOf(instanceId);
    }

    public List<ApprovalTaskRow> findExpiredOrOrphan(UUID instanceId) {
        return mapper.findExpiredOrOrphan(instanceId);
    }

    public void reassign(UUID id, UUID newAssignee, UUID original, int slaHours, UUID actor) {
        if (mapper.reassign(id, newAssignee, original, slaHours, actor) != 1) {
            throw new hk.evr.common.errors.BizException(
                    hk.evr.common.errors.ErrorCode.BIZ_409_STATE_CONFLICT, "任務狀態已變更，無法重派");
        }
        auditWriter.ok("approval.task.reassigned", "approval_task", id.toString());
    }

    public List<UUID> expireOverdue() {
        return mapper.expireOverdue();
    }

    public int countByDept(UUID instanceId, String deptCode) {
        return mapper.countByDept(instanceId, deptCode);
    }

    public ApprovalTaskRow findByInstanceAndDept(UUID instanceId, String deptCode) {
        return mapper.selectByInstanceAndDept(instanceId, deptCode);
    }

    public static OffsetDateTime slaDue(OffsetDateTime from, int hours) {
        return from.plusHours(hours);
    }
}
