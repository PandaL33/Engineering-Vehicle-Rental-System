package hk.evr.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import hk.evr.app.api.dto.BillingDtos;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.domain.billing.Reconcile;
import hk.evr.domain.workflow.ApprovalDecision;
import hk.evr.domain.workflow.ApprovalNode;
import hk.evr.infra.db.entity.ApprovalInboxRow;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.FinanceSalesOrderLineRow;
import hk.evr.infra.db.entity.FinanceSalesOrderRow;
import hk.evr.infra.db.entity.QuotationLineRow;
import hk.evr.infra.db.entity.QuotationRow;
import hk.evr.infra.repository.ApprovalTaskRepository;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.FinanceSalesOrderRepository;
import hk.evr.infra.repository.QuotationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 财务销售订单服务（§3.7 / AC-30）。
 *
 * <p>由**已通过**的报价单逐行深拷贝生成（单价/规则快照/折扣/金额原样），
 * 不做任何重算；提交后走 AP-9，通过前校验金额差异必须为 0。
 */
@Service
public class FinanceSalesOrderService {

    private final FinanceSalesOrderRepository salesOrders;
    private final QuotationRepository quotations;
    private final DepartmentRepository departmentRepository;
    private final ApprovalEngine approvalEngine;
    private final ApprovalTaskRepository approvalTasks;
    private final ApprovalService approvalService;
    private final QuotationService quotationService;
    private final AuditWriter auditWriter;
    private final ObjectMapper objectMapper;

    public FinanceSalesOrderService(FinanceSalesOrderRepository salesOrders, QuotationRepository quotations,
                                    DepartmentRepository departmentRepository, ApprovalEngine approvalEngine,
                                    ApprovalTaskRepository approvalTasks, ApprovalService approvalService,
                                    QuotationService quotationService, AuditWriter auditWriter,
                                    ObjectMapper objectMapper) {
        this.salesOrders = salesOrders;
        this.quotations = quotations;
        this.departmentRepository = departmentRepository;
        this.approvalEngine = approvalEngine;
        this.approvalTasks = approvalTasks;
        this.approvalService = approvalService;
        this.quotationService = quotationService;
        this.auditWriter = auditWriter;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public BillingDtos.SalesOrderView create(BillingDtos.CreateSalesOrderRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        UUID quotationId = AttachmentService.parseUuid(req.getQuotationId(), "quotationId");
        QuotationRow quotation = quotations.get(quotationId);
        if (!"APPROVED".equals(quotation.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "quotation",
                    "僅已通過審核的報價單可生成銷售訂單（當前 " + quotation.getStatus() + "）");
        }
        if (salesOrders.countActiveByQuotation(quotationId) > 0) {
            throw BizException.of(ErrorCode.BIZ_409_DUPLICATE, "quotationId",
                    "該報價單已生成銷售訂單，不可重複生成");
        }
        List<QuotationLineRow> quotationLines = quotations.lines(quotationId);
        if (quotationLines.isEmpty()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "lines", "報價單沒有明細行");
        }
        List<FinanceSalesOrderLineRow> lines = new ArrayList<>();
        for (QuotationLineRow source : quotationLines) {
            FinanceSalesOrderLineRow line = new FinanceSalesOrderLineRow();
            line.setQuotationLineId(source.getId());
            line.setItemType(source.getItemType());
            line.setDescription(source.getDescription());
            line.setQty(source.getQty());
            line.setUnit(source.getUnit());
            line.setUnitPriceSnapshot(source.getUnitPriceSnapshot());
            line.setRuleSnapshot(source.getRuleSnapshot());
            line.setDiscountAmount(source.getDiscountAmount());
            line.setAmount(source.getAmount());
            line.setSourceType(source.getSourceType());
            line.setSourceId(source.getSourceId());
            line.setPriceDeviationFlag(source.getPriceDeviationFlag());
            line.setCreatedBy(ctx.userId());
            line.setUpdatedBy(ctx.userId());
            lines.add(line);
        }
        List<String> problems = new ArrayList<>(Reconcile.checkLines(BillingLines.salesOrder(lines)));
        problems.addAll(Reconcile.checkTotals(BillingLines.salesOrder(lines), quotation.getDiscountAmount(),
                quotation.getTotal()));
        if (lines.size() != quotationLines.size()) {
            problems.add("深拷貝行數與報價行數不一致");
        }
        BillingLines.requireConsistent(problems, "financeSo");

        FinanceSalesOrderRow so = new FinanceSalesOrderRow();
        so.setSoNo(salesOrders.nextSoNo());
        so.setOrderId(quotation.getOrderId());
        so.setQuotationId(quotationId);
        so.setCurrency(quotation.getCurrency());
        so.setSubtotal(quotation.getSubtotal());
        so.setDiscountAmount(quotation.getDiscountAmount());
        so.setTotal(quotation.getTotal());
        so.setStatus("DRAFT");
        so.setPreparedBy(ctx.userId());
        so.setPriceRuleSnapshotId(quotation.getPriceRuleSnapshotId());
        UUID finDept = deptId("FIN", ctx);
        so.setDeptId(finDept);
        so.setOwnerDeptId(finDept);
        so.setCreatedBy(ctx.userId());
        so.setUpdatedBy(ctx.userId());
        salesOrders.create(so, lines);
        auditWriter.ok("finso.create", "finance_sales_order", so.getId().toString());
        return view(salesOrders.findRaw(so.getId()));
    }

    @Transactional
    public BillingDtos.SalesOrderView submit(UUID id) {
        ScopeContext ctx = ScopeContextHolder.require();
        FinanceSalesOrderRow so = salesOrders.get(id);
        if (!"DRAFT".equals(so.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "financeSo", "僅草稿銷售訂單可提交");
        }
        requireOwnerDept(so, ctx);
        salesOrders.updateStatus(id, "DRAFT", "PENDING", ctx.userId());
        approvalEngine.openSequentialFor(ApprovalNode.AP_9, ApprovalEngine.OBJECT_FIN_SO, id, so.getOrderId(),
                ApprovalEngine.FLOW_FIN_SO, (long) so.getVersion(), "提交銷售訂單 " + so.getSoNo(), ctx.userId());
        auditWriter.ok("finso.submit", "finance_sales_order", id.toString());
        return view(salesOrders.findRaw(id));
    }

    @Transactional
    public BillingDtos.SalesOrderView review(UUID id, BillingDtos.ReviewRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        FinanceSalesOrderRow so = salesOrders.get(id);
        if (!"PENDING".equals(so.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "financeSo", "銷售訂單不在待審核狀態");
        }
        ApprovalDecision decision = parseDecision(req.getDecision());
        var instance = approvalEngine.requireInFlight(ApprovalEngine.OBJECT_FIN_SO, id,
                ApprovalEngine.FLOW_FIN_SO, ApprovalNode.AP_9.code());
        approvalService.decide(pendingTaskOf(instance.getId()), decision, req.getNote(), null);
        auditWriter.ok("finso.review", "finance_sales_order", id.toString());
        return view(salesOrders.findRaw(id));
    }

    public List<BillingDtos.SalesOrderView> list(String status, String orderId, int page, int size) {
        UUID order = orderId == null || orderId.isBlank() ? null : UUID.fromString(orderId);
        List<BillingDtos.SalesOrderView> views = new ArrayList<>();
        for (FinanceSalesOrderRow row : salesOrders.search(status, order, page, size)) {
            views.add(view(row));
        }
        return views;
    }

    public long count(String status, String orderId) {
        UUID order = orderId == null || orderId.isBlank() ? null : UUID.fromString(orderId);
        return salesOrders.count(status, order);
    }

    public BillingDtos.SalesOrderView get(UUID id) {
        return view(salesOrders.get(id));
    }

    BillingDtos.SalesOrderView view(FinanceSalesOrderRow row) {
        BillingDtos.SalesOrderView view = new BillingDtos.SalesOrderView();
        view.setId(row.getId().toString());
        view.setSoNo(row.getSoNo());
        view.setOrderId(row.getOrderId().toString());
        view.setOrderNo(row.getOrderNo());
        view.setQuotationId(row.getQuotationId().toString());
        view.setQuoteNo(row.getQuoteNo());
        view.setCustomerName(row.getCustomerName());
        view.setCurrency(row.getCurrency());
        view.setSubtotal(row.getSubtotal());
        view.setDiscountAmount(row.getDiscountAmount());
        view.setTotal(row.getTotal());
        view.setStatus(row.getStatus());
        view.setCreatedAt(row.getCreatedAt());
        view.setApprovedAt(row.getApprovedAt());
        view.setVersion(row.getVersion());
        List<BillingDtos.LineView> lines = new ArrayList<>();
        for (FinanceSalesOrderLineRow line : salesOrders.lines(row.getId())) {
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
            item.setSourceType(line.getSourceType());
            item.setSourceId(line.getSourceId() == null ? null : line.getSourceId().toString());
            item.setPriceDeviationFlag(line.getPriceDeviationFlag());
            item.setQuotationLineId(line.getQuotationLineId().toString());
            item.setRuleSnapshot(quotationService.ruleSnapshot(line.getRuleSnapshot()));
            lines.add(item);
        }
        view.setLines(lines);
        return view;
    }

    private void requireOwnerDept(FinanceSalesOrderRow row, ScopeContext ctx) {
        if (ctx.isAdmin()) {
            return;
        }
        if (ctx.deptId() == null || !ctx.deptId().equals(row.getOwnerDeptId())) {
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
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
