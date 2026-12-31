package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.DepartmentTaskRow;
import hk.evr.infra.mapper.DepartmentTaskMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** 部门任务仓储（四部门会签）。 */
@Repository
public class DepartmentTaskRepository {

    private final DepartmentTaskMapper mapper;
    private final AuditWriter auditWriter;

    public DepartmentTaskRepository(DepartmentTaskMapper mapper, AuditWriter auditWriter) {
        this.mapper = mapper;
        this.auditWriter = auditWriter;
    }

    public DepartmentTaskRow get(UUID id) {
        DepartmentTaskRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("task.read", "department_task", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public DepartmentTaskRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<DepartmentTaskRow> search(String deptCode, String status, UUID orderId, LocalDate workDate,
                                          int page, int size) {
        return mapper.search(deptCode, status, orderId, workDate, size, (page - 1) * size);
    }

    public long count(String deptCode, String status, UUID orderId, LocalDate workDate) {
        return mapper.count(deptCode, status, orderId, workDate);
    }

    public List<DepartmentTaskRow> byOrderRound(UUID orderId, int roundNo) {
        return mapper.byOrderRound(orderId, roundNo);
    }

    /** 部门成员视角：只返回本部门任务（TASK_READ DEPT）。 */
    public List<DepartmentTaskRow> byOrderRoundScoped(UUID orderId, int roundNo) {
        return mapper.byOrderRoundScoped(orderId, roundNo);
    }

    /** 审批引擎回查本部门执行记录（B-1）：不做数据范围，归属由 approval_task 判定。 */
    public List<DepartmentTaskRow> listRawByOrderRoundDept(UUID orderId, int roundNo, String deptCode) {
        return mapper.selectRawByOrderRoundDept(orderId, roundNo, deptCode);
    }

    public int countPendingAll(UUID orderId, int roundNo) {
        return mapper.countPendingAll(orderId, roundNo);
    }

    public int countAll(UUID orderId, int roundNo) {
        return mapper.countAll(orderId, roundNo);
    }

    public DepartmentTaskRow upsert(DepartmentTaskRow row, UUID actor) {
        row.setId(row.getId() == null ? UuidV7.generate() : row.getId());
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        mapper.upsert(row);
        return row;
    }

    public void updatePayload(UUID id, OffsetDateTime plannedAt, String payload, UUID actor, int version) {
        if (mapper.updatePayload(id, plannedAt, payload, actor, version) != 1) {
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
    }

    public boolean confirm(UUID id, UUID actor) {
        boolean ok = mapper.confirm(id, actor) == 1;
        if (ok) {
            auditWriter.ok("task.confirm", "department_task", id.toString());
        }
        return ok;
    }

    public boolean reject(UUID id, String reason, UUID actor) {
        boolean ok = mapper.reject(id, reason, actor) == 1;
        if (ok) {
            auditWriter.ok("task.reject", "department_task", id.toString());
        }
        return ok;
    }

    public int voidPendingByOrder(UUID orderId, int roundNo, UUID actor) {
        return mapper.voidPendingByOrder(orderId, roundNo, actor);
    }

    /** T17：本輪全部未終結任務（含已確認）作廢。 */
    public int voidAllByOrderRound(UUID orderId, int roundNo, UUID actor) {
        return mapper.voidAllByOrderRound(orderId, roundNo, actor);
    }

    public int cancelByOrder(UUID orderId, UUID actor) {
        return mapper.cancelByOrder(orderId, actor);
    }
}
