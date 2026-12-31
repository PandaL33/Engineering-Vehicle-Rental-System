package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.AssignmentHoseWorkerRow;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.ResourceBookingRow;
import hk.evr.infra.mapper.AssignmentMapper;
import hk.evr.infra.mapper.BookingMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 派工与占用仓储（assignment + resource_booking 必须同事务写入）。 */
@Repository
public class DispatchRepository {

    private final AssignmentMapper assignmentMapper;
    private final BookingMapper bookingMapper;
    private final AuditWriter auditWriter;

    public DispatchRepository(AssignmentMapper assignmentMapper, BookingMapper bookingMapper,
                              AuditWriter auditWriter) {
        this.assignmentMapper = assignmentMapper;
        this.bookingMapper = bookingMapper;
        this.auditWriter = auditWriter;
    }

    public AssignmentRow get(UUID id) {
        AssignmentRow row = assignmentMapper.selectScopedById(id);
        if (row == null) {
            if (assignmentMapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("dispatch.assignment.read", "assignment", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public AssignmentRow findRaw(UUID id) {
        return assignmentMapper.selectRawById(id);
    }

    public List<AssignmentRow> byOrder(UUID orderId) {
        return assignmentMapper.byOrder(orderId);
    }

    /** 内部（部门会签/订单详情）：可见性由订单先行校验。 */
    public List<AssignmentRow> systemByOrder(UUID orderId) {
        return assignmentMapper.systemByOrder(orderId);
    }

    /** 需求行级排号锁，避免 max(seq_no)+1 并发撞唯一键。 */
    public void lockRequirementSeq(UUID requirementId) {
        assignmentMapper.lockRequirementSeq(requirementId);
    }

    public List<AssignmentRow> byRequirement(UUID requirementId) {
        return assignmentMapper.byRequirement(requirementId);
    }

    public int countActiveByRequirement(UUID requirementId) {
        return assignmentMapper.countActiveByRequirement(requirementId);
    }

    public int maxSeq(UUID requirementId) {
        return assignmentMapper.maxSeq(requirementId);
    }

    public AssignmentRow create(AssignmentRow row, UUID actor) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setRevision(row.getRevision() == null ? 1 : row.getRevision());
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        row.setAssignedBy(actor);
        assignmentMapper.insert(row);
        auditWriter.ok("dispatch.assignment.create", "assignment", row.getId().toString());
        return row;
    }

    public AssignmentRow update(AssignmentRow row, UUID actor) {
        row.setUpdatedBy(actor);
        if (assignmentMapper.update(row) != 1) {
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        auditWriter.ok("dispatch.assignment.update", "assignment", row.getId().toString());
        return row;
    }

    public void updateStatus(UUID id, String from, String to, UUID actor) {
        if (assignmentMapper.updateStatus(id, from, to, actor) != 1) {
            throw new BizException(ErrorCode.BIZ_409_STATE_CONFLICT);
        }
    }

    public void updateStatusBulk(UUID orderId, List<String> fromStatuses, String to, UUID actor) {
        assignmentMapper.updateStatusBulk(orderId, fromStatuses, to, actor);
    }

    /** 駁喉工人數變更屬派工實質變更（T17a），必須推進修訂號。 */
    public void bumpRevision(UUID assignmentId, UUID actor) {
        assignmentMapper.bumpRevision(assignmentId, actor);
    }

    // ---------------- resource_booking ----------------

    public ResourceBookingRow hold(String resourceType, UUID resourceId, String occupied,
                                   String sourceType, UUID sourceId, String status, UUID actor) {
        ResourceBookingRow row = new ResourceBookingRow();
        row.setId(UuidV7.generate());
        row.setResourceType(resourceType);
        row.setResourceId(resourceId);
        row.setOccupied(occupied);
        row.setSourceType(sourceType);
        row.setSourceId(sourceId);
        row.setStatus(status == null ? "CONFIRMED" : status);
        row.setCreatedBy(actor);
        bookingMapper.insert(row);
        return row;
    }

    public void releaseBooking(UUID bookingId) {
        bookingMapper.release(bookingId);
    }

    public void releaseBySource(String sourceType, UUID sourceId) {
        bookingMapper.releaseBySource(sourceType, sourceId);
    }

    public List<Map<String, Object>> conflicts(String resourceType, UUID resourceId, String window) {
        return bookingMapper.conflicts(resourceType, resourceId, window);
    }

    public int countOverlap(String resourceType, UUID resourceId, String window) {
        return bookingMapper.countOverlap(resourceType, resourceId, window);
    }

    public UUID previousSiteId(String resourceType, UUID resourceId, String at) {
        return bookingMapper.previousSiteId(resourceType, resourceId, at);
    }

    public UUID nextSiteId(String resourceType, UUID resourceId, String at) {
        return bookingMapper.nextSiteId(resourceType, resourceId, at);
    }

    /** 前邻接占用（结束时刻 + 该派工 after 缓冲），用于 M-04 单向取大间距判定。 */
    public Map<String, Object> previousAdjacent(String resourceType, UUID resourceId, String window) {
        return bookingMapper.previousAdjacent(resourceType, resourceId, window);
    }

    /** 后邻接占用（开始时刻 + 该派工 before 缓冲）。 */
    public Map<String, Object> nextAdjacent(String resourceType, UUID resourceId, String window) {
        return bookingMapper.nextAdjacent(resourceType, resourceId, window);
    }

    // ---------------- 駁喉工 ----------------

    public void addHoseWorker(UUID assignmentId, UUID workerId, java.math.BigDecimal hours, UUID actor) {
        AssignmentHoseWorkerRow row = new AssignmentHoseWorkerRow();
        row.setId(UuidV7.generate());
        row.setAssignmentId(assignmentId);
        row.setWorkerOperatorId(workerId);
        row.setWorkHours(hours);
        row.setConfirmedBy(actor);
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        assignmentMapper.insertHoseWorker(row);
    }

    public void removeHoseWorker(UUID assignmentId, UUID workerId) {
        assignmentMapper.deleteHoseWorker(assignmentId, workerId);
    }

    public List<AssignmentHoseWorkerRow> hoseWorkers(UUID assignmentId) {
        return assignmentMapper.hoseWorkers(assignmentId);
    }

    public int countHoseWorkers(UUID assignmentId) {
        return assignmentMapper.countHoseWorkers(assignmentId);
    }
}
