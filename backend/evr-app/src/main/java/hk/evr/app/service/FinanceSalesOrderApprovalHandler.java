package hk.evr.app.service;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.domain.billing.Reconcile;
import hk.evr.domain.order.OrderAction;
import hk.evr.domain.order.OrderStatus;
import hk.evr.infra.db.entity.FinanceSalesOrderLineRow;
import hk.evr.infra.db.entity.FinanceSalesOrderRow;
import hk.evr.infra.db.entity.QuotationRow;
import hk.evr.infra.repository.FinanceSalesOrderRepository;
import hk.evr.infra.repository.QuotationRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * AP-9：财务销售订单审核。
 *
 * <p>核心口径（AC-30）：SO 由报价深拷贝而来，**金额差异必须为 0**，
 * 行集合与报价行一一对应；任何差异都拒绝过审（422），不自动抹平。
 */
@Component
public class FinanceSalesOrderApprovalHandler implements ApprovalObjectHandler {

    private final FinanceSalesOrderRepository salesOrders;
    private final QuotationRepository quotations;
    private final OrderStageAdvancer advancer;

    public FinanceSalesOrderApprovalHandler(FinanceSalesOrderRepository salesOrders,
                                            QuotationRepository quotations, OrderStageAdvancer advancer) {
        this.salesOrders = salesOrders;
        this.quotations = quotations;
        this.advancer = advancer;
    }

    @Override
    public String objectType() {
        return ApprovalEngine.OBJECT_FIN_SO;
    }

    @Override
    public void beforeApprove(UUID objectId, ScopeContext ctx) {
        FinanceSalesOrderRow so = requirePending(objectId);
        QuotationRow quotation = quotations.findRaw(so.getQuotationId());
        if (quotation == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        List<String> problems = new ArrayList<>();
        if (!"APPROVED".equals(quotation.getStatus())) {
            problems.add("來源報價單未通過審核（" + quotation.getStatus() + "）");
        }
        List<FinanceSalesOrderLineRow> soLines = salesOrders.lines(objectId);
        List<Reconcile.Line> lines = BillingLines.salesOrder(soLines);
        problems.addAll(Reconcile.checkLines(lines));
        problems.addAll(Reconcile.checkTotals(lines, so.getDiscountAmount(), so.getTotal()));
        if (so.getTotal().compareTo(quotation.getTotal()) != 0) {
            problems.add("銷售訂單合計(" + so.getTotal().toPlainString() + ") 與報價("
                    + quotation.getTotal().toPlainString() + ") 不一致");
        }
        if (soLines.size() != quotations.lines(quotation.getId()).size()) {
            problems.add("銷售訂單行數與報價行數不一致");
        }
        BillingLines.requireConsistent(problems, "financeSo");
    }

    @Override
    public void onApproved(UUID objectId, int roundNo, ScopeContext ctx) {
        FinanceSalesOrderRow so = requirePending(objectId);
        salesOrders.markApproved(objectId, ctx.userId());
        advancer.advance(so.getOrderId(), OrderStatus.QUOTE_DONE, OrderStatus.SO_DONE,
                OrderAction.FIN_SO_APPROVE, ctx);
    }

    @Override
    public void onRejected(UUID objectId, int roundNo, String reason, ScopeContext ctx) {
        FinanceSalesOrderRow so = salesOrders.findRaw(objectId);
        if (so == null || !"PENDING".equals(so.getStatus())) {
            return;
        }
        salesOrders.markRejected(objectId, ctx.userId());
    }

    private FinanceSalesOrderRow requirePending(UUID objectId) {
        FinanceSalesOrderRow row = salesOrders.findRaw(objectId);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!"PENDING".equals(row.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "financeSo",
                    "銷售訂單不在待審核狀態（" + row.getStatus() + "）");
        }
        return row;
    }
}
