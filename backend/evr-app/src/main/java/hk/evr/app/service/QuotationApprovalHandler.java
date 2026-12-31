package hk.evr.app.service;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.domain.billing.Reconcile;
import hk.evr.domain.order.OrderAction;
import hk.evr.domain.order.OrderStatus;
import hk.evr.infra.db.entity.QuotationLineRow;
import hk.evr.infra.db.entity.QuotationRow;
import hk.evr.infra.repository.QuotationRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** AP-8：报价单审核。通过前校验行金额与单头合计一致，通过后订单进入 QUOTE_DONE（T22）。 */
@Component
public class QuotationApprovalHandler implements ApprovalObjectHandler {

    private final QuotationRepository quotations;
    private final OrderStageAdvancer advancer;

    public QuotationApprovalHandler(QuotationRepository quotations, OrderStageAdvancer advancer) {
        this.quotations = quotations;
        this.advancer = advancer;
    }

    @Override
    public String objectType() {
        return ApprovalEngine.OBJECT_QUOTATION;
    }

    @Override
    public void beforeApprove(UUID objectId, ScopeContext ctx) {
        QuotationRow row = requirePending(objectId);
        List<QuotationLineRow> lines = quotations.lines(objectId);
        if (lines.isEmpty()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "lines", "報價單沒有明細行，不可審核");
        }
        List<String> problems = new ArrayList<>(Reconcile.checkLines(BillingLines.quotation(lines)));
        problems.addAll(Reconcile.checkTotals(BillingLines.quotation(lines), row.getDiscountAmount(),
                row.getTotal()));
        BillingLines.requireConsistent(problems, "quotation");
    }

    @Override
    public void onApproved(UUID objectId, int roundNo, ScopeContext ctx) {
        QuotationRow row = requirePending(objectId);
        quotations.markApproved(objectId, ctx.userId());
        advancer.advance(row.getOrderId(), OrderStatus.WS_APPROVED, OrderStatus.QUOTE_DONE,
                OrderAction.QUOTATION_APPROVE, ctx);
    }

    @Override
    public void onRejected(UUID objectId, int roundNo, String reason, ScopeContext ctx) {
        QuotationRow row = quotations.findRaw(objectId);
        if (row == null || !"PENDING".equals(row.getStatus())) {
            return;
        }
        quotations.markRejected(objectId, ctx.userId());
    }

    private QuotationRow requirePending(UUID objectId) {
        QuotationRow row = quotations.findRaw(objectId);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!"PENDING".equals(row.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "quotation",
                    "報價單不在待審核狀態（" + row.getStatus() + "）");
        }
        return row;
    }
}
