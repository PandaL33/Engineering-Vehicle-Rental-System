package hk.evr.app.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import hk.evr.app.api.dto.BillingDtos;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.domain.billing.PricingEngine;
import hk.evr.domain.billing.PricingRule;
import hk.evr.domain.billing.Reconcile;
import hk.evr.domain.workflow.ApprovalDecision;
import hk.evr.domain.workflow.ApprovalNode;
import hk.evr.infra.db.entity.ApprovalInboxRow;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.AttachmentRow;
import hk.evr.infra.db.entity.CustomerPriceAgreementRow;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.MaterialRow;
import hk.evr.infra.db.entity.OrderRequirementRow;
import hk.evr.infra.db.entity.PricingRuleRow;
import hk.evr.infra.db.entity.QuotationLineRow;
import hk.evr.infra.db.entity.QuotationRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.db.entity.WorksheetMaterialRow;
import hk.evr.infra.db.entity.WorksheetRow;
import hk.evr.infra.repository.ApprovalTaskRepository;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.MaterialRepository;
import hk.evr.infra.repository.OrderRepository;
import hk.evr.infra.repository.QuotationRepository;
import hk.evr.infra.repository.WorksheetRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 报价單服务（§3.7 / AC-22 / AC-23）。
 *
 * <p>口径：
 * <ul>
 *   <li>只有**全部派工都有已审施工單**才可开单（NI-04），缺单返回 422 清单；</li>
 *   <li>台班/加班按当前生效 pricing_rule 拆分（最低计费工时只在报价侧生效）；</li>
 *   <li>客户协议价命中即覆盖单价并置 price_deviation_flag，不静默替换；</li>
 *   <li>行级 rule_snapshot 冻结：开单后切换规则不改变历史金额；</li>
 *   <li>提交后走 AP-8 单审，通过由处理器把订单推进到 QUOTE_DONE（T22）。</li>
 * </ul>
 */
@Service
public class QuotationService {

    private final QuotationRepository quotations;
    private final WorksheetRepository worksheets;
    private final MaterialRepository materials;
    private final DispatchRepository dispatchRepository;
    private final OrderRepository orderRepository;
    private final DepartmentRepository departmentRepository;
    private final ApprovalEngine approvalEngine;
    private final ApprovalTaskRepository approvalTasks;
    private final ApprovalService approvalService;
    private final AuditWriter auditWriter;
    private final ObjectMapper objectMapper;

    public QuotationService(QuotationRepository quotations, WorksheetRepository worksheets,
                            MaterialRepository materials, DispatchRepository dispatchRepository,
                            OrderRepository orderRepository, DepartmentRepository departmentRepository,
                            ApprovalEngine approvalEngine, ApprovalTaskRepository approvalTasks,
                            ApprovalService approvalService, AuditWriter auditWriter, ObjectMapper objectMapper) {
        this.quotations = quotations;
        this.worksheets = worksheets;
        this.materials = materials;
        this.dispatchRepository = dispatchRepository;
        this.orderRepository = orderRepository;
        this.departmentRepository = departmentRepository;
        this.approvalEngine = approvalEngine;
        this.approvalTasks = approvalTasks;
        this.approvalService = approvalService;
        this.auditWriter = auditWriter;
        this.objectMapper = objectMapper;
    }

    // ---------------- 建单 ----------------

    @Transactional
    public BillingDtos.QuotationView create(BillingDtos.CreateQuotationRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        UUID orderId = AttachmentService.parseUuid(req.getOrderId(), "orderId");
        RentalOrderRow order = orderRepository.get(orderId);
        List<AssignmentRow> assignments = activeAssignments(orderId);
        List<WorksheetRow> approved = worksheets.approvedByOrder(orderId);
        List<String> missing = new ArrayList<>();
        for (AssignmentRow assignment : assignments) {
            boolean covered = approved.stream().anyMatch(w -> assignment.getId().equals(w.getAssignmentId()));
            if (!covered) {
                missing.add(assignment.getId().toString());
            }
        }
        if (!missing.isEmpty() || approved.isEmpty()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "worksheets",
                    "尚有派工沒有已審核施工單，不可開報價：" + missing);
        }
        QuotationRow active = quotations.latestActiveByOrder(orderId);
        if (active != null && !"REJECTED".equals(active.getStatus())) {
            return view(active);
        }
        LocalDate workDate = workDateOf(orderId);
        PricingRuleRow ruleRow = materials.requiredRuleRow(workDate);
        PricingRule rule = MaterialRepository.toDomain(ruleRow);
        PricingEngine engine = new PricingEngine(rule);
        String ruleJson = json(engine.snapshot());

        List<QuotationLineRow> lines = new ArrayList<>();
        BigDecimal regularHours = BigDecimal.ZERO;
        BigDecimal overtimeHours = BigDecimal.ZERO;
        for (WorksheetRow sheet : approved) {
            regularHours = regularHours.add(nullSafe(sheet.getWorkHours()));
            overtimeHours = overtimeHours.add(nullSafe(sheet.getOvertimeHours()));
        }
        PricingEngine.WorkSplit split = engine.split(regularHours.add(overtimeHours));
        UUID pumpModelId = pumpModelOf(orderId);
        BigDecimal baseRate = rule.baseHourRate();
        Agreed pump = agreed(order.getCustomerId(), "PUMP_HOUR", pumpModelId, null, workDate, baseRate);
        if (split.regularHours().signum() > 0) {
            lines.add(line("PUMP_HOUR", "泵送台班（" + split.regularHours().stripTrailingZeros().toPlainString()
                            + " 小時）", split.regularHours(), "HOUR", pump.unitPrice, pump.deviated,
                    ruleJson, "WORKSHEET", approved.get(0).getId(), ctx.userId()));
        }
        if (split.overtimeHours().signum() > 0) {
            BigDecimal overtimeBase = engine.overtimeRate();
            Agreed overtime = agreed(order.getCustomerId(), "OVERTIME", pumpModelId, null, workDate,
                    overtimeBase);
            lines.add(line("OVERTIME", "加班（" + split.overtimeHours().stripTrailingZeros().toPlainString()
                            + " 小時 × " + rule.overtimeMultiplier() + "）", split.overtimeHours(), "HOUR",
                    overtime.unitPrice, overtime.deviated, ruleJson, "WORKSHEET", approved.get(0).getId(),
                    ctx.userId()));
        }

        Map<UUID, BigDecimal> materialQty = new LinkedHashMap<>();
        for (WorksheetRow sheet : approved) {
            for (WorksheetMaterialRow material : worksheets.materials(sheet.getId())) {
                materialQty.merge(material.getMaterialId(), material.getQty(), BigDecimal::add);
            }
        }
        for (Map.Entry<UUID, BigDecimal> entry : materialQty.entrySet()) {
            MaterialRow material = materials.material(entry.getKey());
            Agreed agreedMaterial = agreed(order.getCustomerId(), "MATERIAL", null, material.getId(), workDate,
                    material.getDefaultPrice());
            lines.add(line("MATERIAL", material.getName(), entry.getValue(), material.getUnit(),
                    agreedMaterial.unitPrice, agreedMaterial.deviated, ruleJson, "MATERIAL", material.getId(),
                    ctx.userId()));
        }
        if (rule.towingFee().signum() > 0) {
            Agreed towing = agreed(order.getCustomerId(), "TOWING", null, null, workDate, rule.towingFee());
            lines.add(line("TOWING", "拖車費", BigDecimal.ONE, "次", towing.unitPrice, towing.deviated,
                    ruleJson, "MANUAL", null, ctx.userId()));
        }
        int hoseWorkers = 0;
        for (AssignmentRow assignment : assignments) {
            hoseWorkers += dispatchRepository.hoseWorkers(assignment.getId()).size();
        }
        if (hoseWorkers > 0 && rule.hoseFeePerPerson().signum() > 0) {
            Agreed hose = agreed(order.getCustomerId(), "HOSE", null, null, workDate, rule.hoseFeePerPerson());
            lines.add(line("HOSE", "駁喉工（" + hoseWorkers + " 人）", BigDecimal.valueOf(hoseWorkers), "人",
                    hose.unitPrice, hose.deviated, ruleJson, "MANUAL", null, ctx.userId()));
        }
        if (rule.nightSurchargePct() != null && rule.nightSurchargePct().signum() > 0) {
            BigDecimal baseAmount = lines.stream()
                    .filter(l -> "PUMP_HOUR".equals(l.getItemType()) || "OVERTIME".equals(l.getItemType()))
                    .map(QuotationLineRow::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal surcharge = engine.nightSurcharge(baseAmount);
            if (surcharge.signum() > 0) {
                lines.add(line("NIGHT_SURCHARGE", "夜間附加（" + rule.nightSurchargePct() + "%）", BigDecimal.ONE,
                        "次", surcharge, false, ruleJson, "MANUAL", null, ctx.userId()));
            }
        }

        BigDecimal subtotal = BigDecimal.ZERO;
        for (QuotationLineRow line : lines) {
            subtotal = subtotal.add(line.getAmount());
        }
        QuotationRow quotation = new QuotationRow();
        quotation.setQuoteNo(quotations.nextQuoteNo());
        quotation.setOrderId(orderId);
        quotation.setCurrency(rule.currency());
        quotation.setSubtotal(subtotal);
        quotation.setDiscountAmount(BigDecimal.ZERO);
        quotation.setTotal(subtotal);
        quotation.setStatus("DRAFT");
        quotation.setPreparedBy(ctx.userId());
        quotation.setPriceRuleSnapshotId(ruleRow.getId());
        UUID salesDept = deptId("SALES", ctx);
        quotation.setDeptId(salesDept);
        quotation.setOwnerDeptId(salesDept);
        quotation.setCreatedBy(ctx.userId());
        quotation.setUpdatedBy(ctx.userId());
        quotations.create(quotation, lines);
        auditWriter.ok("quotation.create", "quotation", quotation.getId().toString());
        return view(quotations.findRaw(quotation.getId()));
    }

    // ---------------- 编辑（仅 DRAFT） ----------------

    @Transactional
    public BillingDtos.QuotationView update(UUID id, BillingDtos.QuotationUpdateRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        QuotationRow quotation = quotations.get(id);
        if (!"DRAFT".equals(quotation.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "quotation", "僅草稿報價單可編輯");
        }
        requireOwnerDept(quotation, ctx);
        if (req.getVersion() != null && req.getVersion() != quotation.getVersion()) {
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        Map<UUID, BigDecimal> discounts = new HashMap<>();
        if (req.getLines() != null) {
            for (BillingDtos.LineDiscount discount : req.getLines()) {
                discounts.put(AttachmentService.parseUuid(discount.getLineId(), "lineId"),
                        discount.getDiscountAmount() == null ? BigDecimal.ZERO : discount.getDiscountAmount());
            }
        }
        List<QuotationLineRow> lines = quotations.lines(id);
        for (QuotationLineRow line : lines) {
            BigDecimal discount = discounts.getOrDefault(line.getId(), line.getDiscountAmount());
            if (discount.signum() < 0) {
                throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "lines", "行折扣不可為負");
            }
            BigDecimal gross = line.getQty().multiply(line.getUnitPriceSnapshot()).setScale(2, RoundingMode.HALF_UP);
            if (discount.compareTo(gross) > 0) {
                throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "lines", "行折扣不可大於行金額");
            }
            BigDecimal amount = gross.subtract(discount);
            if (discount.compareTo(line.getDiscountAmount()) != 0) {
                quotations.updateLine(id, line.getId(), discount, amount, ctx.userId());
            }
            line.setDiscountAmount(discount);
            line.setAmount(amount);
        }
        BigDecimal headerDiscount = req.getDiscountAmount() == null
                ? quotation.getDiscountAmount() : req.getDiscountAmount();
        if (headerDiscount.signum() < 0) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "discountAmount", "單頭折扣不可為負");
        }
        BigDecimal subtotal = lines.stream().map(QuotationLineRow::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal total = subtotal.subtract(headerDiscount);
        if (total.signum() < 0) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "total", "合計不可為負");
        }
        List<String> problems = new ArrayList<>(Reconcile.checkLines(BillingLines.quotation(lines)));
        problems.addAll(Reconcile.checkTotals(BillingLines.quotation(lines), headerDiscount, total));
        BillingLines.requireConsistent(problems, "quotation");

        quotation.setSubtotal(subtotal);
        quotation.setDiscountAmount(headerDiscount);
        quotation.setTotal(total);
        quotation.setUpdatedBy(ctx.userId());
        quotations.updateHeader(quotation);
        auditWriter.ok("quotation.update", "quotation", id.toString());
        return view(quotations.findRaw(id));
    }

    // ---------------- 提交与审核 ----------------

    @Transactional
    public BillingDtos.QuotationView submit(UUID id) {
        ScopeContext ctx = ScopeContextHolder.require();
        QuotationRow quotation = quotations.get(id);
        if (!"DRAFT".equals(quotation.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "quotation", "僅草稿報價單可提交");
        }
        requireOwnerDept(quotation, ctx);
        quotations.updateStatus(id, "DRAFT", "PENDING", ctx.userId());
        approvalEngine.openSequentialFor(ApprovalNode.AP_8, ApprovalEngine.OBJECT_QUOTATION, id,
                quotation.getOrderId(), ApprovalEngine.FLOW_QUOTATION, (long) quotation.getVersion(),
                "提交報價單 " + quotation.getQuoteNo(), ctx.userId());
        auditWriter.ok("quotation.submit", "quotation", id.toString());
        return view(quotations.findRaw(id));
    }

    @Transactional
    public BillingDtos.QuotationView review(UUID id, BillingDtos.ReviewRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        QuotationRow quotation = quotations.get(id);
        if (!"PENDING".equals(quotation.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "quotation", "報價單不在待審核狀態");
        }
        ApprovalDecision decision = parseDecision(req.getDecision());
        var instance = approvalEngine.requireInFlight(ApprovalEngine.OBJECT_QUOTATION, id,
                ApprovalEngine.FLOW_QUOTATION, ApprovalNode.AP_8.code());
        approvalService.decide(pendingTaskOf(instance.getId()), decision, req.getNote(), null);
        auditWriter.ok("quotation.review", "quotation", id.toString());
        return view(quotations.findRaw(id));
    }

    // ---------------- 查询 ----------------

    public List<BillingDtos.QuotationView> list(String status, String orderId, int page, int size) {
        UUID order = orderId == null || orderId.isBlank() ? null : UUID.fromString(orderId);
        List<BillingDtos.QuotationView> views = new ArrayList<>();
        for (QuotationRow row : quotations.search(status, order, page, size)) {
            views.add(view(row));
        }
        return views;
    }

    public long count(String status, String orderId) {
        UUID order = orderId == null || orderId.isBlank() ? null : UUID.fromString(orderId);
        return quotations.count(status, order);
    }

    public BillingDtos.QuotationView get(UUID id) {
        return view(quotations.get(id));
    }

    // ---------------- 内部 ----------------

    BillingDtos.QuotationView view(QuotationRow row) {
        BillingDtos.QuotationView view = new BillingDtos.QuotationView();
        view.setId(row.getId().toString());
        view.setQuoteNo(row.getQuoteNo());
        view.setOrderId(row.getOrderId().toString());
        view.setOrderNo(row.getOrderNo());
        view.setCustomerName(row.getCustomerName());
        view.setCurrency(row.getCurrency());
        view.setSubtotal(row.getSubtotal());
        view.setDiscountAmount(row.getDiscountAmount());
        view.setTotal(row.getTotal());
        view.setStatus(row.getStatus());
        view.setSapQuoteNo(row.getSapQuoteNo());
        view.setSapQuoteAmount(row.getSapQuoteAmount());
        view.setCreatedAt(row.getCreatedAt());
        view.setApprovedAt(row.getApprovedAt());
        view.setVersion(row.getVersion());
        List<BillingDtos.LineView> lines = new ArrayList<>();
        for (QuotationLineRow line : quotations.lines(row.getId())) {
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
            item.setRuleSnapshot(ruleSnapshot(line.getRuleSnapshot()));
            lines.add(item);
        }
        view.setLines(lines);
        return view;
    }

    Map<String, Object> ruleSnapshot(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private void requireOwnerDept(QuotationRow row, ScopeContext ctx) {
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

    private List<AssignmentRow> activeAssignments(UUID orderId) {
        List<AssignmentRow> active = new ArrayList<>();
        for (AssignmentRow assignment : dispatchRepository.systemByOrder(orderId)) {
            if (!"CANCELLED".equals(assignment.getStatus()) && !"RELEASED".equals(assignment.getStatus())) {
                active.add(assignment);
            }
        }
        return active;
    }

    private LocalDate workDateOf(UUID orderId) {
        List<OrderRequirementRow> requirements = orderRepository.requirements(orderId);
        return requirements.isEmpty() ? LocalDate.now() : requirements.get(0).getWorkDate();
    }

    private UUID pumpModelOf(UUID orderId) {
        List<OrderRequirementRow> requirements = orderRepository.requirements(orderId);
        return requirements.isEmpty() ? null : requirements.get(0).getPumpModelId();
    }

    private UUID deptId(String code, ScopeContext ctx) {
        DepartmentRow dept = departmentRepository.findByCode(code);
        return dept == null ? ctx.deptId() : dept.getId();
    }

    private QuotationLineRow line(String itemType, String description, BigDecimal qty, String unit,
                                 BigDecimal unitPrice, boolean deviated, String ruleJson, String sourceType,
                                 UUID sourceId, UUID actor) {
        QuotationLineRow line = new QuotationLineRow();
        line.setItemType(itemType);
        line.setDescription(description);
        line.setQty(qty.setScale(2, RoundingMode.HALF_UP));
        line.setUnit(unit);
        line.setUnitPriceSnapshot(unitPrice.setScale(2, RoundingMode.HALF_UP));
        line.setDiscountAmount(BigDecimal.ZERO);
        line.setAmount(qty.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP));
        line.setRuleSnapshot(ruleJson);
        line.setSourceType(sourceType);
        line.setSourceId(sourceId);
        line.setPriceDeviationFlag(deviated);
        line.setCreatedBy(actor);
        line.setUpdatedBy(actor);
        return line;
    }

    /** 协议价命中即覆盖单价；与标准价不同则置偏差标记。 */
    private Agreed agreed(UUID customerId, String itemType, UUID pumpModelId, UUID materialId, LocalDate date,
                          BigDecimal standard) {
        CustomerPriceAgreementRow agreement = materials.agreement(customerId, itemType, pumpModelId, materialId,
                date);
        if (agreement == null) {
            return new Agreed(standard, false);
        }
        return new Agreed(agreement.getUnitPrice(), agreement.getUnitPrice().compareTo(standard) != 0);
    }

    private BigDecimal nullSafe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }

    private ApprovalDecision parseDecision(String value) {
        try {
            return ApprovalDecision.valueOf(String.valueOf(value).toUpperCase());
        } catch (IllegalArgumentException e) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "decision", "僅支援 APPROVED / REJECTED");
        }
    }

    private static final class Agreed {
        private final BigDecimal unitPrice;
        private final boolean deviated;

        private Agreed(BigDecimal unitPrice, boolean deviated) {
            this.unitPrice = unitPrice;
            this.deviated = deviated;
        }
    }
}
