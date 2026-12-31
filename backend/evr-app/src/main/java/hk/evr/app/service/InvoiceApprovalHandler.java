package hk.evr.app.service;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.domain.billing.Reconcile;
import hk.evr.domain.order.OrderAction;
import hk.evr.domain.order.OrderStatus;
import hk.evr.infra.db.entity.InvoiceLineRow;
import hk.evr.infra.db.entity.InvoiceRow;
import hk.evr.infra.repository.InvoiceRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * AP-10：Invoice 审核。
 *
 * <p>通过前必须具备「当前版本的销售签名」且金额 > 0；通过时取号并置 ISSUED。
 * 取号与状态推进在同一条 SQL 完成（PENDING_REVIEW → ISSUED），并发审核只有一个成功。
 */
@Component
public class InvoiceApprovalHandler implements ApprovalObjectHandler {

    private final InvoiceRepository invoices;
    private final OrderStageAdvancer advancer;

    public InvoiceApprovalHandler(InvoiceRepository invoices, OrderStageAdvancer advancer) {
        this.invoices = invoices;
        this.advancer = advancer;
    }

    @Override
    public String objectType() {
        return ApprovalEngine.OBJECT_INVOICE;
    }

    @Override
    public void beforeApprove(UUID objectId, ScopeContext ctx) {
        InvoiceRow row = requirePendingReview(objectId);
        if (invoices.signatureOfVersion(objectId, row.getVersion()) == null) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "signature",
                    "發票缺少當前版本的銷售簽名，不可審核通過");
        }
        if (row.getTotal() == null || row.getTotal().signum() <= 0) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "total", "發票金額必須大於 0");
        }
        List<InvoiceLineRow> lines = invoices.lines(objectId);
        List<Reconcile.Line> reconcile = BillingLines.invoice(lines);
        List<String> problems = new ArrayList<>(Reconcile.checkLines(reconcile));
        problems.addAll(Reconcile.checkTotals(reconcile, row.getDiscountAmount(), row.getSubtotal()));
        if (row.getSubtotal().subtract(row.getDiscountAmount()).add(row.getTaxAmount())
                .compareTo(row.getTotal()) != 0) {
            problems.add("小計−折扣+稅額不等于合計（三層金額差異不為 0）");
        }
        BillingLines.requireConsistent(problems, "invoice");
    }

    @Override
    public void onApproved(UUID objectId, int roundNo, ScopeContext ctx) {
        InvoiceRow row = requirePendingReview(objectId);
        InvoiceRepository.IssuedNumber number = invoices.allocateNumber();
        if (!invoices.issue(objectId, number, ctx.userId())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "invoice",
                    "發票狀態已變更，取號失敗（請刷新後重試）");
        }
        advancer.advance(row.getOrderId(), OrderStatus.SO_DONE, OrderStatus.INVOICE_ISSUED,
                OrderAction.INVOICE_APPROVE, ctx);
    }

    @Override
    public void onRejected(UUID objectId, int roundNo, String reason, ScopeContext ctx) {
        InvoiceRow row = invoices.findRaw(objectId);
        if (row == null || !"PENDING_REVIEW".equals(row.getStatus())) {
            return;
        }
        invoices.markRejected(objectId, ctx.userId());
    }

    private InvoiceRow requirePendingReview(UUID objectId) {
        InvoiceRow row = invoices.findRaw(objectId);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!"PENDING_REVIEW".equals(row.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "invoice",
                    "發票不在待審核狀態（" + row.getStatus() + "）");
        }
        return row;
    }
}
