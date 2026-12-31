package hk.evr.app.service;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.errors.FieldDetail;
import hk.evr.domain.dispatch.OccupiedRange;
import hk.evr.infra.db.entity.ResourceBookingRow;
import hk.evr.infra.repository.DispatchRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 资源占用的唯一写入口（方案 §3.10）。
 *
 * <p>并发安全三层：
 * <ol>
 *   <li>预检给出可读的 409；</li>
 *   <li>并发穿透时 PG 抛 {@code 23P01}：先 {@code ROLLBACK TO SAVEPOINT} 让事务恢复可用，
 *       再回查占用来源，翻译成带明细的 409（否则回查会因事务已中止而抛 UncategorizedSQLException）；</li>
 *   <li>{@code 40001/40P01}（序列化失败/死锁）由调用方按退避重试，见 {@code DispatchService#assign}。</li>
 * </ol>
 */
@Service
public class BookingService {

    private final DispatchRepository dispatchRepository;

    public BookingService(DispatchRepository dispatchRepository) {
        this.dispatchRepository = dispatchRepository;
    }

    @Transactional
    public UUID holdPump(UUID pumpId, OccupiedRange range, UUID assignmentId, UUID actor) {
        return hold("PUMP", pumpId, range, assignmentId, actor, "泵車");
    }

    @Transactional
    public UUID holdOperator(UUID operatorId, OccupiedRange range, UUID assignmentId, UUID actor) {
        return hold("OPERATOR", operatorId, range, assignmentId, actor, "機手");
    }

    private UUID hold(String type, UUID resourceId, OccupiedRange range, UUID assignmentId, UUID actor,
                      String label) {
        List<Map<String, Object>> conflicts = dispatchRepository.conflicts(type, resourceId, range.toPgRange());
        if (!conflicts.isEmpty()) {
            throw conflictError(label, conflicts, range);
        }
        Object savepoint = TransactionAspectSupport.currentTransactionStatus().createSavepoint();
        try {
            ResourceBookingRow row = dispatchRepository.hold(type, resourceId, range.toPgRange(),
                    "ASSIGNMENT", assignmentId, "CONFIRMED", actor);
            return row.getId();
        } catch (DataIntegrityViolationException e) {
            if (!isExclusionViolation(e)) {
                throw e;
            }
            // 事务已中止，必须先回到保存点，否则后续 SELECT 会抛 UncategorizedSQLException
            TransactionAspectSupport.currentTransactionStatus().rollbackToSavepoint(savepoint);
            throw conflictError(label, dispatchRepository.conflicts(type, resourceId, range.toPgRange()), range);
        }
    }

    /** 维修/休假等非派工占用。 */
    @Transactional
    public UUID holdForMaintenance(UUID pumpId, OccupiedRange range, UUID maintenanceId, UUID actor) {
        List<Map<String, Object>> conflicts = dispatchRepository.conflicts("PUMP", pumpId, range.toPgRange());
        if (!conflicts.isEmpty()) {
            throw conflictError("泵車", conflicts, range);
        }
        Object savepoint = TransactionAspectSupport.currentTransactionStatus().createSavepoint();
        try {
            ResourceBookingRow row = dispatchRepository.hold("PUMP", pumpId, range.toPgRange(),
                    "MAINTENANCE", maintenanceId, "CONFIRMED", actor);
            return row.getId();
        } catch (DataIntegrityViolationException e) {
            if (!isExclusionViolation(e)) {
                throw e;
            }
            TransactionAspectSupport.currentTransactionStatus().rollbackToSavepoint(savepoint);
            throw conflictError("泵車", dispatchRepository.conflicts("PUMP", pumpId, range.toPgRange()), range);
        }
    }

    public void release(UUID bookingId) {
        if (bookingId != null) {
            dispatchRepository.releaseBooking(bookingId);
        }
    }

    public void releaseAssignment(UUID assignmentId) {
        dispatchRepository.releaseBySource("ASSIGNMENT", assignmentId);
    }

    public void releaseMaintenance(UUID maintenanceId) {
        dispatchRepository.releaseBySource("MAINTENANCE", maintenanceId);
    }

    private boolean isExclusionViolation(DataIntegrityViolationException e) {
        Throwable cause = e.getMostSpecificCause();
        String sqlState = cause instanceof java.sql.SQLException ? ((java.sql.SQLException) cause).getSQLState() : null;
        return "23P01".equals(sqlState) || String.valueOf(cause.getMessage()).contains("ex_booking_no_overlap");
    }

    private BizException conflictError(String label, List<Map<String, Object>> conflicts, OccupiedRange range) {
        List<FieldDetail> details = new ArrayList<>();
        StringBuilder msg = new StringBuilder(label).append(" 於 ").append(range.toPgRange()).append(" 已被佔用");
        for (Map<String, Object> c : conflicts) {
            String orderNo = c.get("order_no") == null ? null : String.valueOf(c.get("order_no"));
            String occupied = c.get("occupied") == null ? "" : String.valueOf(c.get("occupied"));
            details.add(new FieldDetail("occupied", occupied + (orderNo == null ? "" : "（訂單 " + orderNo + "）")));
            if (orderNo != null) {
                msg.append("：訂單 ").append(orderNo);
            }
        }
        return new BizException(ErrorCode.BIZ_409_SLOT_CONFLICT, msg.toString(), details);
    }
}
