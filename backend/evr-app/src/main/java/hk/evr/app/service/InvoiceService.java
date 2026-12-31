package hk.evr.app.service;

import hk.evr.app.api.dto.BillingDtos;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.util.UuidV7;
import hk.evr.domain.billing.Reconcile;
import hk.evr.domain.workflow.ApprovalDecision;
import hk.evr.domain.workflow.ApprovalNode;
import hk.evr.infra.db.entity.ApprovalInboxRow;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.AttachmentRow;
import hk.evr.infra.db.entity.CustomerRow;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.FinanceSalesOrderLineRow;
import hk.evr.infra.db.entity.FinanceSalesOrderRow;
import hk.evr.infra.db.entity.InvoiceLineRow;
import hk.evr.infra.db.entity.InvoiceRow;
import hk.evr.infra.db.entity.InvoiceSignatureRow;
import hk.evr.infra.db.entity.QuotationRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.repository.ApprovalTaskRepository;
import hk.evr.infra.repository.CustomerRepository;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.FinanceSalesOrderRepository;
import hk.evr.infra.repository.InvoiceRepository;
import hk.evr.infra.repository.OrderRepository;
import hk.evr.infra.repository.QuotationRepository;
import hk.evr.infra.repository.WorksheetRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Invoice 服务（§3.7 / AC-30 / AP-10）。
 *
 * <p>口径：
 * <ul>
 *   <li>一键开票 = 销售订单行**逐行深拷贝**，单价/规则快照/折扣/金额原样，不重算；</li>
 *   <li>开票前 NI-04：全部派工都有已审施工單；三层金额差异必须为 0；</li>
 *   <li>0 元（或负数）拒绝开票；</li>
 *   <li>销售签名绑定当前单据版本；无当前版本签名不可过审（AP-10）；</li>
 *   <li>审批通过时取号（INV-yyyyMM-0001），作废保留号码，序列连续不跳号。</li>
 * </ul>
 */
@Service
public class InvoiceService {

    private static final ZoneId HK = ZoneId.of("Asia/Hong_Kong");

    private final InvoiceRepository invoices;
    private final FinanceSalesOrderRepository salesOrders;
    private final QuotationRepository quotations;
    private final WorksheetRepository worksheets;
    private final DispatchRepository dispatchRepository;
    private final OrderRepository orderRepository;
    private final CustomerRepository customerRepository;
    private final DepartmentRepository departmentRepository;
    private final AttachmentService attachmentService;
    private final ApprovalEngine approvalEngine;
    private final ApprovalTaskRepository approvalTasks;
    private final ApprovalService approvalService;
    private final AuditWriter auditWriter;

    public InvoiceService(InvoiceRepository invoices, FinanceSalesOrderRepository salesOrders,
                          QuotationRepository quotations, WorksheetRepository worksheets,
                          DispatchRepository dispatchRepository, OrderRepository orderRepository,
                          CustomerRepository customerRepository, DepartmentRepository departmentRepository,
                          AttachmentService attachmentService, ApprovalEngine approvalEngine,
                          ApprovalTaskRepository approvalTasks, ApprovalService approvalService,
                          AuditWriter auditWriter) {
        this.invoices = invoices;
        this.salesOrders = salesOrders;
        this.quotations = quotations;
        this.worksheets = worksheets;
        this.dispatchRepository = dispatchRepository;
        this.orderRepository = orderRepository;
        this.customerRepository = customerRepository;
        this.departmentRepository = departmentRepository;
        this.attachmentService = attachmentService;
        this.approvalEngine = approvalEngine;
        this.approvalTasks = approvalTasks;
        this.approvalService = approvalService;
        this.auditWriter = auditWriter;
    }

    @Transactional
    public BillingDtos.InvoiceView create(BillingDtos.CreateInvoiceRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        UUID soId = AttachmentService.parseUuid(req.getFinanceSoId(), "financeSoId");
        FinanceSalesOrderRow so = salesOrders.get(soId);
        if (!"APPROVED".equals(so.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "financeSo",
                    "僅已通過審核的銷售訂單可開票（當前 " + so.getStatus() + "）");
        }
        int expected = activeAssignments(so.getOrderId());
        int approvedSheets = worksheets.countApprovedByOrder(so.getOrderId());
        if (expected == 0 || approvedSheets < expected) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "worksheets",
                    "訂單仍有未審核施工單（已審 " + approvedSheets + "/" + expected + "），不可開票");
        }
        if (invoices.countActiveByFinanceSo(soId) > 0) {
            throw BizException.of(ErrorCode.BIZ_409_DUPLICATE, "financeSoId", "該銷售訂單已開票，不可重複開立");
        }
        List<FinanceSalesOrderLineRow> soLines = salesOrders.lines(soId);
        if (soLines.isEmpty()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "lines", "銷售訂單沒有明細行");
        }
        List<InvoiceLineRow> lines = new ArrayList<>();
        List<UUID> sources = new ArrayList<>();
        for (FinanceSalesOrderLineRow source : soLines) {
            InvoiceLineRow line = new InvoiceLineRow();
            line.setItemType(source.getItemType());
            line.setDescription(source.getDescription());
            line.setQty(source.getQty());
            line.setUnit(source.getUnit());
            line.setUnitPriceSnapshot(source.getUnitPriceSnapshot());
            line.setRuleSnapshot(source.getRuleSnapshot());
            line.setDiscountAmount(source.getDiscountAmount());
            line.setAmount(source.getAmount());
            line.setSourceSoLineId(source.getId());
            line.setCreatedBy(ctx.userId());
            line.setUpdatedBy(ctx.userId());
            lines.add(line);
            sources.add(source.getId());
        }
        List<String> problems = new ArrayList<>(Reconcile.checkSources(sources));
        problems.addAll(Reconcile.checkLines(BillingLines.invoice(lines)));
        problems.addAll(Reconcile.checkTotals(BillingLines.invoice(lines), BigDecimal.ZERO, so.getSubtotal()));
        if (so.getTotal().signum() <= 0) {
            problems.add("發票金額必須大於 0（不支援 0 元開票）");
        }
        BillingLines.requireConsistent(problems, "invoice");

        RentalOrderRow order = orderRepository.findRaw(so.getOrderId());
        if (order == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        CustomerRow customer = customerRepository.findRaw(order.getCustomerId());
        if (customer == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        InvoiceRow invoice = new InvoiceRow();
        invoice.setFinanceSoId(soId);
        invoice.setOrderId(so.getOrderId());
        invoice.setCustomerId(customer.getId());
        invoice.setBillingName(customer.getName());
        invoice.setBillingAddress(customer.getBillingAddress());
        invoice.setCurrency(so.getCurrency());
        invoice.setSubtotal(so.getSubtotal());
        invoice.setDiscountAmount(so.getDiscountAmount() == null ? BigDecimal.ZERO : so.getDiscountAmount());
        invoice.setTaxAmount(BigDecimal.ZERO);
        invoice.setTotal(so.getTotal());
        invoice.setDueDate(LocalDate.now(HK).plusDays(
                customer.getPaymentTermDays() == null ? 30 : customer.getPaymentTermDays()));
        invoice.setStatus("DRAFT");
        UUID finDept = deptId("FIN", ctx);
        invoice.setDeptId(finDept);
        invoice.setOwnerDeptId(finDept);
        invoice.setCreatedBy(ctx.userId());
        invoice.setUpdatedBy(ctx.userId());
        invoices.create(invoice, lines);
        auditWriter.ok("invoice.create", "invoice", invoice.getId().toString());
        return view(invoices.findRaw(invoice.getId()));
    }

    /** 销售签名：绑定当前版本；签名后进入待审核并开 AP-10。 */
    @Transactional
    public BillingDtos.InvoiceView sign(UUID id, BillingDtos.SignRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        InvoiceRow invoice = invoices.get(id);
        if (!"DRAFT".equals(invoice.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "invoice",
                    "僅草稿發票可簽名（當前 " + invoice.getStatus() + "）");
        }
        AttachmentRow file = attachmentService.bindToInvoice(id, req.getFileId(), invoice.getOwnerDeptId());
        if (file.getSha256() == null) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "fileId", "簽名文件缺少校驗值");
        }
        InvoiceSignatureRow signature = new InvoiceSignatureRow();
        signature.setInvoiceId(id);
        // 签名绑定「提交审核后的版本」：签名本身推进 DRAFT→PENDING_REVIEW 并使 version+1，
        // 审批时校验的就是这个版本；版本一旦再变（例如作废重开）必须重新签名。
        signature.setInvoiceVersion(invoice.getVersion() + 1);
        signature.setSignerId(ctx.userId());
        signature.setFileId(file.getId());
        signature.setSignHash(file.getSha256());
        invoices.addSignature(signature);
        invoices.updateStatus(id, "DRAFT", "PENDING_REVIEW", ctx.userId(), invoice.getVersion());
        approvalEngine.openSequentialFor(ApprovalNode.AP_10, ApprovalEngine.OBJECT_INVOICE, id,
                invoice.getOrderId(), ApprovalEngine.FLOW_INVOICE, (long) invoice.getVersion(),
                "提交發票審核 " + invoice.getId(), ctx.userId());
        auditWriter.ok("invoice.sign", "invoice", id.toString());
        return view(invoices.findRaw(id));
    }

    @Transactional
    public BillingDtos.InvoiceView approve(UUID id) {
        return decide(id, ApprovalDecision.APPROVED, null);
    }

    @Transactional
    public BillingDtos.InvoiceView review(UUID id, BillingDtos.ReviewRequest req) {
        return decide(id, parseDecision(req.getDecision()), req.getNote());
    }

    private BillingDtos.InvoiceView decide(UUID id, ApprovalDecision decision, String note) {
        ScopeContext ctx = ScopeContextHolder.require();
        InvoiceRow invoice = invoices.get(id);
        if (!"PENDING_REVIEW".equals(invoice.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "invoice", "發票不在待審核狀態");
        }
        var instance = approvalEngine.requireInFlight(ApprovalEngine.OBJECT_INVOICE, id,
                ApprovalEngine.FLOW_INVOICE, ApprovalNode.AP_10.code());
        approvalService.decide(pendingTaskOf(instance.getId()), decision, note, null);
        auditWriter.ok("invoice.review", "invoice", id.toString());
        return view(invoices.findRaw(id));
    }

    /** 作废：保留号码（VOID），仅草稿或已开立可作废。 */
    @Transactional
    public BillingDtos.InvoiceView voidInvoice(UUID id, BillingDtos.VoidRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        if (req.getReason() == null || req.getReason().isBlank()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "reason", "作廢必須填寫原因");
        }
        InvoiceRow invoice = invoices.get(id);
        if (!"DRAFT".equals(invoice.getStatus()) && !"ISSUED".equals(invoice.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "invoice",
                    "僅草稿或已開立的發票可作廢（當前 " + invoice.getStatus() + "）");
        }
        invoices.voidInvoice(id, invoice.getStatus(), req.getReason(), ctx.userId());
        auditWriter.ok("invoice.void", "invoice", id.toString());
        return view(invoices.findRaw(id));
    }

    public List<BillingDtos.InvoiceView> list(String status, String orderId, int page, int size) {
        UUID order = orderId == null || orderId.isBlank() ? null : UUID.fromString(orderId);
        List<BillingDtos.InvoiceView> views = new ArrayList<>();
        for (InvoiceRow row : invoices.search(status, order, page, size)) {
            views.add(view(row));
        }
        return views;
    }

    public long count(String status, String orderId) {
        UUID order = orderId == null || orderId.isBlank() ? null : UUID.fromString(orderId);
        return invoices.count(status, order);
    }

    public BillingDtos.InvoiceView get(UUID id) {
        return view(invoices.get(id));
    }

    /** 三层金额对账预览：按当前数据给出差异，不阻断（开票守卫另行强制为 0）。 */
    public BillingDtos.ReconcilePreview preview(UUID orderId) {
        orderRepository.get(orderId);
        BillingDtos.ReconcilePreview preview = new BillingDtos.ReconcilePreview();
        preview.setOrderId(orderId.toString());
        QuotationRow quotation = quotations.latestActiveByOrder(orderId);
        FinanceSalesOrderRow so = salesOrders.latestByOrder(orderId);
        List<InvoiceRow> activeInvoices = invoices.activeByOrder(orderId);
        InvoiceRow invoice = activeInvoices.isEmpty() ? null : activeInvoices.get(0);
        preview.setQuotationTotal(quotation == null ? null : quotation.getTotal());
        preview.setSalesOrderTotal(so == null ? null : so.getTotal());
        preview.setInvoiceTotal(invoice == null ? null : invoice.getTotal());
        List<String> problems = new ArrayList<>();
        if (quotation != null && so != null && quotation.getTotal().compareTo(so.getTotal()) != 0) {
            problems.add("報價與銷售訂單金額不一致");
        }
        if (so != null && invoice != null && so.getTotal().compareTo(invoice.getTotal()) != 0) {
            problems.add("銷售訂單與發票金額不一致");
        }
        preview.setProblems(problems);
        preview.setConsistent(problems.isEmpty());
        return preview;
    }

    BillingDtos.InvoiceView view(InvoiceRow row) {
        BillingDtos.InvoiceView view = new BillingDtos.InvoiceView();
        view.setId(row.getId().toString());
        view.setInvoiceNo(row.getInvoiceNo());
        view.setInvoiceSeq(row.getInvoiceSeq());
        view.setFinanceSoId(row.getFinanceSoId().toString());
        view.setSoNo(row.getSoNo());
        view.setOrderId(row.getOrderId().toString());
        view.setOrderNo(row.getOrderNo());
        view.setCustomerName(row.getCustomerName());
        view.setBillingName(row.getBillingName());
        view.setBillingAddress(row.getBillingAddress());
        view.setCurrency(row.getCurrency());
        view.setSubtotal(row.getSubtotal());
        view.setDiscountAmount(row.getDiscountAmount());
        view.setTaxAmount(row.getTaxAmount());
        view.setTotal(row.getTotal());
        view.setDueDate(row.getDueDate());
        view.setStatus(row.getStatus());
        view.setIssuedAt(row.getIssuedAt());
        view.setCreatedAt(row.getCreatedAt());
        view.setVersion(row.getVersion());
        List<BillingDtos.LineView> lines = new ArrayList<>();
        for (InvoiceLineRow line : invoices.lines(row.getId())) {
            BillingDtos.LineView item = new BillingDtos.LineView();
            item.setId(line.getId().toString());
            item.setLineNo(line.getLineNo());
            item.setItemType(line.getItemType());
            item.setDescription(line.getDescription());
            item.setQty(line.getQty());
            item.setUnit(line.getUnit());
            item.setUnitPrice(line.getUnitPriceSnapshot());
            item.setDiscountAmount(line.getDiscountAmount());
            item.setAmount(line.getAmount());
            item.setSourceSoLineId(line.getSourceSoLineId().toString());
            lines.add(item);
        }
        view.setLines(lines);
        List<BillingDtos.SignatureView> signatures = new ArrayList<>();
        for (InvoiceSignatureRow signature : invoices.signatures(row.getId())) {
            BillingDtos.SignatureView item = new BillingDtos.SignatureView();
            item.setId(signature.getId().toString());
            item.setInvoiceVersion(signature.getInvoiceVersion());
            item.setSignerId(signature.getSignerId().toString());
            item.setFileId(signature.getFileId().toString());
            item.setSignHash(signature.getSignHash());
            item.setSignedAt(signature.getSignedAt());
            signatures.add(item);
        }
        view.setSignatures(signatures);
        return view;
    }

    private int activeAssignments(UUID orderId) {
        int count = 0;
        for (AssignmentRow assignment : dispatchRepository.systemByOrder(orderId)) {
            if (!"CANCELLED".equals(assignment.getStatus()) && !"RELEASED".equals(assignment.getStatus())) {
                count++;
            }
        }
        return count;
    }

    private UUID pendingTaskOf(UUID instanceId) {
        for (ApprovalInboxRow task : approvalTasks.byInstance(instanceId)) {
            if ("PENDING".equals(task.getStatus())) {
                return task.getId();
            }
        }
        throw BizException.of(ErrorCode.BIZ_409_TASK_ALREADY_DECIDED, "status", "該審批實例沒有待處理任務");
    }

    private UUID deptId(String code, ScopeContext ctx) {
        DepartmentRow dept = departmentRepository.findByCode(code);
        return dept == null ? ctx.deptId() : dept.getId();
    }

    private ApprovalDecision parseDecision(String value) {
        try {
            return ApprovalDecision.valueOf(String.valueOf(value).toUpperCase());
        } catch (IllegalArgumentException e) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "decision", "僅支援 APPROVED / REJECTED");
        }
    }
}
