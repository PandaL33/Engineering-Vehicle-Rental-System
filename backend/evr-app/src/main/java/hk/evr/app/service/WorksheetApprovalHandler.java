package hk.evr.app.service;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.domain.order.OrderAction;
import hk.evr.domain.order.OrderStatus;
import hk.evr.domain.worksheet.WorksheetStatus;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.WorksheetRow;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.WorksheetRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** AP-7：施工單审核。通过即锁定；全部施工單通过后订单进入 WS_APPROVED（T21）。 */
@Component
public class WorksheetApprovalHandler implements ApprovalObjectHandler {

    private final WorksheetRepository worksheets;
    private final DispatchRepository dispatchRepository;
    private final OrderStageAdvancer advancer;

    public WorksheetApprovalHandler(WorksheetRepository worksheets, DispatchRepository dispatchRepository,
                                    OrderStageAdvancer advancer) {
        this.worksheets = worksheets;
        this.dispatchRepository = dispatchRepository;
        this.advancer = advancer;
    }

    @Override
    public String objectType() {
        return ApprovalEngine.OBJECT_WORKSHEET;
    }

    @Override
    public void beforeApprove(UUID objectId, ScopeContext ctx) {
        WorksheetRow row = requirePending(objectId);
        if (row.getWorkHours() == null || row.getWorkHours().signum() <= 0) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "workHours", "施工單缺少有效工時，不可審核");
        }
    }

    @Override
    public void onApproved(UUID objectId, int roundNo, ScopeContext ctx) {
        WorksheetRow row = requirePending(objectId);
        worksheets.markApproved(objectId, ctx.userId());
        // 全部施工單均已提交时，订单可能还在 READY（提交侧未推进成功），此处补记 T20
        advancer.advance(row.getOrderId(), OrderStatus.READY, OrderStatus.WS_SUBMITTED,
                OrderAction.WORKSHEET_SUBMIT, ctx);
        int expected = activeAssignments(row.getOrderId());
        int approved = worksheets.countApprovedByOrder(row.getOrderId());
        if (expected > 0 && approved >= expected) {
            advancer.advance(row.getOrderId(), OrderStatus.WS_SUBMITTED, OrderStatus.WS_APPROVED,
                    OrderAction.WORKSHEET_APPROVE, ctx);
        }
    }

    @Override
    public void onRejected(UUID objectId, int roundNo, String reason, ScopeContext ctx) {
        WorksheetRow row = worksheets.findRaw(objectId);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!WorksheetStatus.PENDING.equals(row.getReviewStatus())) {
            return;
        }
        worksheets.markRejected(objectId, ctx.userId(), reason);
    }

    private WorksheetRow requirePending(UUID objectId) {
        WorksheetRow row = worksheets.findRaw(objectId);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!WorksheetStatus.PENDING.equals(row.getReviewStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "worksheet",
                    "施工單不在待審核狀態（" + row.getReviewStatus() + "）");
        }
        return row;
    }

    private int activeAssignments(UUID orderId) {
        int count = 0;
        for (AssignmentRow row : dispatchRepository.systemByOrder(orderId)) {
            if (!"CANCELLED".equals(row.getStatus()) && !"RELEASED".equals(row.getStatus())) {
                count++;
            }
        }
        return count;
    }
}
