package hk.evr.app.api.m4;

import hk.evr.app.api.dto.BillingDtos;
import hk.evr.app.service.FinanceSalesOrderService;
import hk.evr.app.service.InvoiceService;
import hk.evr.app.service.QuotationService;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;
import java.util.UUID;

/** 报价 / 财务销售订单 / Invoice（§3.7）：三层单据 + AP-8/9/10。 */
@RestController
@RequestMapping("/api/v1/billing")
public class BillingController {

    private final QuotationService quotationService;
    private final FinanceSalesOrderService salesOrderService;
    private final InvoiceService invoiceService;

    public BillingController(QuotationService quotationService, FinanceSalesOrderService salesOrderService,
                             InvoiceService invoiceService) {
        this.quotationService = quotationService;
        this.salesOrderService = salesOrderService;
        this.invoiceService = invoiceService;
    }

    // ---------------- 报价 ----------------

    @GetMapping("/quotations")
    @RequirePermission(PermCode.QUOTATION_READ)
    @DataScope(resource = Resource.QUOTATION, perm = PermCode.QUOTATION_READ)
    public Result<List<BillingDtos.QuotationView>> quotations(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "orderId", required = false) String orderId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        return Result.page(quotationService.list(status, orderId, safePage, safeSize), safePage, safeSize,
                quotationService.count(status, orderId), RequestContext.currentRequestId());
    }

    @GetMapping("/quotations/{id}")
    @RequirePermission(PermCode.QUOTATION_READ)
    @DataScope(resource = Resource.QUOTATION, perm = PermCode.QUOTATION_READ)
    public Result<BillingDtos.QuotationView> quotation(@PathVariable String id) {
        return Result.ok(quotationService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping("/quotations")
    @RequirePermission(PermCode.QUOTATION_CREATE)
    @DataScope(resource = Resource.QUOTATION, perm = PermCode.QUOTATION_CREATE)
    public Result<BillingDtos.QuotationView> createQuotation(
            @Valid @RequestBody BillingDtos.CreateQuotationRequest req) {
        return Result.ok(quotationService.create(req), RequestContext.currentRequestId());
    }

    @PatchMapping("/quotations/{id}")
    @RequirePermission(PermCode.QUOTATION_UPDATE)
    @DataScope(resource = Resource.QUOTATION, perm = PermCode.QUOTATION_UPDATE)
    public Result<BillingDtos.QuotationView> updateQuotation(
            @PathVariable String id, @Valid @RequestBody BillingDtos.QuotationUpdateRequest req) {
        return Result.ok(quotationService.update(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/quotations/{id}/submit")
    @RequirePermission(PermCode.QUOTATION_UPDATE)
    @DataScope(resource = Resource.QUOTATION, perm = PermCode.QUOTATION_UPDATE)
    public Result<BillingDtos.QuotationView> submitQuotation(@PathVariable String id) {
        return Result.ok(quotationService.submit(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping("/quotations/{id}/review")
    @RequirePermission(PermCode.QUOTATION_APPROVE)
    @DataScope(resource = Resource.QUOTATION, perm = PermCode.QUOTATION_APPROVE)
    public Result<BillingDtos.QuotationView> reviewQuotation(@PathVariable String id,
                                                             @RequestBody BillingDtos.ReviewRequest req) {
        return Result.ok(quotationService.review(UUID.fromString(id), req),
                RequestContext.currentRequestId());
    }

    // ---------------- 财务销售订单 ----------------

    @GetMapping("/sales-orders")
    @RequirePermission(PermCode.FIN_SO_READ)
    @DataScope(resource = Resource.FINANCE_SALES_ORDER, perm = PermCode.FIN_SO_READ)
    public Result<List<BillingDtos.SalesOrderView>> salesOrders(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "orderId", required = false) String orderId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        return Result.page(salesOrderService.list(status, orderId, safePage, safeSize), safePage, safeSize,
                salesOrderService.count(status, orderId), RequestContext.currentRequestId());
    }

    @GetMapping("/sales-orders/{id}")
    @RequirePermission(PermCode.FIN_SO_READ)
    @DataScope(resource = Resource.FINANCE_SALES_ORDER, perm = PermCode.FIN_SO_READ)
    public Result<BillingDtos.SalesOrderView> salesOrder(@PathVariable String id) {
        return Result.ok(salesOrderService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping("/sales-orders")
    @RequirePermission(PermCode.FIN_SO_CREATE)
    @DataScope(resource = Resource.FINANCE_SALES_ORDER, perm = PermCode.FIN_SO_CREATE)
    public Result<BillingDtos.SalesOrderView> createSalesOrder(
            @Valid @RequestBody BillingDtos.CreateSalesOrderRequest req) {
        return Result.ok(salesOrderService.create(req), RequestContext.currentRequestId());
    }

    @PostMapping("/sales-orders/{id}/submit")
    @RequirePermission(PermCode.FIN_SO_CREATE)
    @DataScope(resource = Resource.FINANCE_SALES_ORDER, perm = PermCode.FIN_SO_CREATE)
    public Result<BillingDtos.SalesOrderView> submitSalesOrder(@PathVariable String id) {
        return Result.ok(salesOrderService.submit(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping("/sales-orders/{id}/review")
    @RequirePermission(PermCode.FIN_SO_APPROVE)
    @DataScope(resource = Resource.FINANCE_SALES_ORDER, perm = PermCode.FIN_SO_APPROVE)
    public Result<BillingDtos.SalesOrderView> reviewSalesOrder(@PathVariable String id,
                                                               @RequestBody BillingDtos.ReviewRequest req) {
        return Result.ok(salesOrderService.review(UUID.fromString(id), req),
                RequestContext.currentRequestId());
    }

    // ---------------- Invoice ----------------

    @GetMapping("/invoices")
    @RequirePermission(PermCode.INVOICE_READ)
    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_READ)
    public Result<List<BillingDtos.InvoiceView>> invoices(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "orderId", required = false) String orderId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        return Result.page(invoiceService.list(status, orderId, safePage, safeSize), safePage, safeSize,
                invoiceService.count(status, orderId), RequestContext.currentRequestId());
    }

    @GetMapping("/invoices/{id}")
    @RequirePermission(PermCode.INVOICE_READ)
    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_READ)
    public Result<BillingDtos.InvoiceView> invoice(@PathVariable String id) {
        return Result.ok(invoiceService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping("/invoices")
    @RequirePermission(PermCode.INVOICE_CREATE)
    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_CREATE)
    public Result<BillingDtos.InvoiceView> createInvoice(
            @Valid @RequestBody BillingDtos.CreateInvoiceRequest req) {
        return Result.ok(invoiceService.create(req), RequestContext.currentRequestId());
    }

    @PostMapping("/invoices/{id}/sign")
    @RequirePermission(PermCode.INVOICE_SIGN)
    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_SIGN)
    public Result<BillingDtos.InvoiceView> signInvoice(@PathVariable String id,
                                                       @Valid @RequestBody BillingDtos.SignRequest req) {
        return Result.ok(invoiceService.sign(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/invoices/{id}/approve")
    @RequirePermission(PermCode.INVOICE_APPROVE)
    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_APPROVE)
    public Result<BillingDtos.InvoiceView> approveInvoice(@PathVariable String id) {
        return Result.ok(invoiceService.approve(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping("/invoices/{id}/review")
    @RequirePermission(PermCode.INVOICE_APPROVE)
    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_APPROVE)
    public Result<BillingDtos.InvoiceView> reviewInvoice(@PathVariable String id,
                                                         @RequestBody BillingDtos.ReviewRequest req) {
        return Result.ok(invoiceService.review(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/invoices/{id}/void")
    @RequirePermission(PermCode.INVOICE_VOID)
    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_VOID)
    public Result<BillingDtos.InvoiceView> voidInvoice(@PathVariable String id,
                                                       @Valid @RequestBody BillingDtos.VoidRequest req) {
        return Result.ok(invoiceService.voidInvoice(UUID.fromString(id), req),
                RequestContext.currentRequestId());
    }

    @GetMapping("/reconcile-preview")
    @RequirePermission(PermCode.INVOICE_READ)
    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_READ)
    public Result<BillingDtos.ReconcilePreview> preview(@RequestParam("orderId") String orderId) {
        return Result.ok(invoiceService.preview(UUID.fromString(orderId)), RequestContext.currentRequestId());
    }
}
