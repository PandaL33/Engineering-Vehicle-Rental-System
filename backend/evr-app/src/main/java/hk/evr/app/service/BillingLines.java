package hk.evr.app.service;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.domain.billing.Reconcile;
import hk.evr.infra.db.entity.FinanceSalesOrderLineRow;
import hk.evr.infra.db.entity.InvoiceLineRow;
import hk.evr.infra.db.entity.QuotationLineRow;

import java.util.ArrayList;
import java.util.List;

/** 单据行 → 一致性校验输入的统一转换（报价 / 销售订单 / 发票三层共用）。 */
final class BillingLines {

    private BillingLines() {
    }

    static Reconcile.Line ofQuotation(QuotationLineRow row) {
        return new Reconcile.Line(row.getId(), row.getQty(), row.getUnitPriceSnapshot(),
                row.getDiscountAmount(), row.getAmount());
    }

    static Reconcile.Line ofSalesOrder(FinanceSalesOrderLineRow row) {
        return new Reconcile.Line(row.getId(), row.getQty(), row.getUnitPriceSnapshot(),
                row.getDiscountAmount(), row.getAmount());
    }

    static Reconcile.Line ofInvoice(InvoiceLineRow row) {
        return new Reconcile.Line(row.getId(), row.getQty(), row.getUnitPriceSnapshot(),
                row.getDiscountAmount(), row.getAmount());
    }

    static List<Reconcile.Line> quotation(List<QuotationLineRow> rows) {
        List<Reconcile.Line> lines = new ArrayList<>();
        for (QuotationLineRow row : rows) {
            lines.add(ofQuotation(row));
        }
        return lines;
    }

    static List<Reconcile.Line> salesOrder(List<FinanceSalesOrderLineRow> rows) {
        List<Reconcile.Line> lines = new ArrayList<>();
        for (FinanceSalesOrderLineRow row : rows) {
            lines.add(ofSalesOrder(row));
        }
        return lines;
    }

    static List<Reconcile.Line> invoice(List<InvoiceLineRow> rows) {
        List<Reconcile.Line> lines = new ArrayList<>();
        for (InvoiceLineRow row : rows) {
            lines.add(ofInvoice(row));
        }
        return lines;
    }

    /** 把校验问题翻译成 422（差异即缺陷，绝不自动抹平）。 */
    static void requireConsistent(List<String> problems, String field) {
        if (!problems.isEmpty()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, field, String.join("；", problems));
        }
    }
}
