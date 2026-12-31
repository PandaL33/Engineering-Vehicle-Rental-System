package hk.evr.app.service;

import hk.evr.app.api.dto.WorksheetDtos;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.domain.billing.PricingEngine;
import hk.evr.domain.billing.PricingRule;
import hk.evr.domain.order.OrderAction;
import hk.evr.domain.order.OrderStatus;
import hk.evr.domain.workflow.ApprovalDecision;
import hk.evr.domain.workflow.ApprovalNode;
import hk.evr.domain.worksheet.WorksheetStatus;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.AttachmentRow;
import hk.evr.infra.db.entity.ApprovalInboxRow;
import hk.evr.infra.db.entity.MobileTaskRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.db.entity.WorksheetCopyRow;
import hk.evr.infra.db.entity.WorksheetMaterialRow;
import hk.evr.infra.db.entity.WorksheetRow;
import hk.evr.infra.repository.ApprovalTaskRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.MaterialRepository;
import hk.evr.infra.repository.OrderRepository;
import hk.evr.infra.repository.WorksheetRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 施工單服务（§3.6 / AC-20 / AC-21）。
 *
 * <p>三步：① 建草稿（DRAFT）② 绑定照片 ③ 提交（PENDING，AP-7 单审）。
 * 口径：
 * <ul>
 *   <li>工时按进出场自动算（8h 台班 + 超出 1.5 倍加班），人工改写必须填原因并置 is_adjusted；</li>
 *   <li>一单一机一张（UNIQUE assignment_id）；重开只递增版本，旧审批实例保留；</li>
 *   <li>APPROVED 后锁定，只有 DRAFT/REJECTED 可编辑；</li>
 *   <li>clientRequestId 幂等：离线队列重放命中即返回既有单据。</li>
 * </ul>
 */
@Service
public class WorksheetService {

    private final WorksheetRepository worksheets;
    private final AttachmentService attachmentService;
    private final MaterialRepository materials;
    private final DispatchRepository dispatchRepository;
    private final OrderRepository orderRepository;
    private final ApprovalEngine approvalEngine;
    private final ApprovalTaskRepository approvalTasks;
    private final ApprovalService approvalService;
    private final OrderStageAdvancer advancer;
    private final AuditWriter auditWriter;

    public WorksheetService(WorksheetRepository worksheets, AttachmentService attachmentService,
                            MaterialRepository materials, DispatchRepository dispatchRepository,
                            OrderRepository orderRepository, ApprovalEngine approvalEngine,
                            ApprovalTaskRepository approvalTasks, ApprovalService approvalService,
                            OrderStageAdvancer advancer, AuditWriter auditWriter) {
        this.worksheets = worksheets;
        this.attachmentService = attachmentService;
        this.materials = materials;
        this.dispatchRepository = dispatchRepository;
        this.orderRepository = orderRepository;
        this.approvalEngine = approvalEngine;
        this.approvalTasks = approvalTasks;
        this.approvalService = approvalService;
        this.advancer = advancer;
        this.auditWriter = auditWriter;
    }

    // ---------------- 建单 ----------------

    @Transactional
    public WorksheetDtos.WorksheetView create(WorksheetDtos.CreateRequest req, String clientRequestIdHeader) {
        ScopeContext ctx = ScopeContextHolder.require();
        UUID clientRequestId = parseUuidOrNull(clientRequestIdHeader);
        if (clientRequestId != null) {
            WorksheetRow existing = worksheets.findByClientRequestId(clientRequestId);
            if (existing != null) {
                return view(existing);
            }
        }
        UUID assignmentId = AttachmentService.parseUuid(req.getAssignmentId(), "assignmentId");
        AssignmentRow assignment = dispatchRepository.get(assignmentId);
        RentalOrderRow order = orderRepository.get(assignment.getOrderId());
        if (OrderStatus.isTerminal(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "order",
                    "訂單已結束（" + order.getStatus() + "），不可填寫施工單");
        }
        if (!AssignmentStatus.reportable(assignment.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "assignment",
                    "派工狀態 " + assignment.getStatus() + " 不可填寫施工單");
        }
        WorksheetRow existingSheet = worksheets.findByAssignment(assignmentId);
        if (existingSheet != null) {
            // 一单一机一张：重复建单返回既有单据（幂等，不产生第二张）
            return view(existingSheet);
        }
        String pumpModelActual = req.getPumpModelActual();
        if (pumpModelActual == null || pumpModelActual.isBlank()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "pumpModelActual", "必須填寫實際泵機型號");
        }
        PricingRule rule = materials.requiredRule(assignment.getWorkDate());
        Hours hours = resolveHours(req.getCheckInAt(), req.getCheckOutAt(), rule, null, null, null);

        WorksheetRow row = new WorksheetRow();
        row.setSheetNo(worksheets.nextSheetNo());
        row.setOrderId(assignment.getOrderId());
        row.setAssignmentId(assignmentId);
        row.setPumpModelActual(pumpModelActual.trim());
        row.setCheckInAt(req.getCheckInAt());
        row.setCheckOutAt(req.getCheckOutAt());
        row.setWorkHours(hours.regular);
        row.setOvertimeHours(hours.overtime);
        row.setIsAdjusted(false);
        row.setSource("MOBILE");
        row.setDeptId(assignment.getDeptId());
        row.setOwnerDeptId(assignment.getOwnerDeptId() == null ? assignment.getDeptId()
                : assignment.getOwnerDeptId());
        row.setClientRequestId(clientRequestId);
        row.setCreatedBy(ctx.userId());
        row.setUpdatedBy(ctx.userId());
        worksheets.create(row);
        worksheets.replaceMaterials(row.getId(), materialRows(req.getMaterials(), ctx.userId()));
        auditWriter.ok("worksheet.create", "worksheet", row.getId().toString());
        return view(row);
    }

    // ---------------- 编辑（草稿 / 驳回补录） ----------------

    @Transactional
    public WorksheetDtos.WorksheetView update(UUID id, WorksheetDtos.UpdateRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        WorksheetRow row = worksheets.get(id);
        requireEditable(row);
        requireEditableBy(row, ctx);
        int expectedVersion = req.getVersion() == null ? row.getVersion() : req.getVersion();
        if (expectedVersion != row.getVersion()) {
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        if (req.getPumpModelActual() != null && !req.getPumpModelActual().isBlank()) {
            row.setPumpModelActual(req.getPumpModelActual().trim());
        }
        OffsetDateTime checkIn = req.getCheckInAt() == null ? row.getCheckInAt() : req.getCheckInAt();
        OffsetDateTime checkOut = req.getCheckOutAt() == null ? row.getCheckOutAt() : req.getCheckOutAt();
        PricingRule rule = materials.requiredRule(workDateOf(row));
        Hours hours;
        if (req.getWorkHours() == null && req.getOvertimeHours() == null
                && Boolean.TRUE.equals(row.getIsAdjusted())) {
            // 未提交工时字段时保留既有的人工修正（不能静默回退成自动值，否则留痕丢失）
            hours = new Hours(row.getWorkHours(), row.getOvertimeHours(), true);
        } else {
            hours = resolveHours(checkIn, checkOut, rule, req.getWorkHours(), req.getOvertimeHours(),
                    req.getAdjustReason());
        }
        row.setCheckInAt(checkIn);
        row.setCheckOutAt(checkOut);
        row.setWorkHours(hours.regular);
        row.setOvertimeHours(hours.overtime);
        row.setIsAdjusted(hours.adjusted);
        row.setAdjustReason(hours.adjusted
                ? (req.getAdjustReason() == null ? row.getAdjustReason() : req.getAdjustReason())
                : null);
        row.setUpdatedBy(ctx.userId());
        worksheets.updateDraft(row);
        if (req.getMaterials() != null) {
            worksheets.replaceMaterials(id, materialRows(req.getMaterials(), ctx.userId()));
        }
        auditWriter.ok("worksheet.update", "worksheet", id.toString());
        return view(row);
    }

    // ---------------- 绑定照片 ----------------

    @Transactional
    public WorksheetDtos.WorksheetView bindPhotos(UUID id, WorksheetDtos.PhotoRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        WorksheetRow row = worksheets.get(id);
        requireEditable(row);
        requireEditableBy(row, ctx);
        List<UUID> bound = attachmentService.bindToWorksheet(id, req.getAttachmentIds(), row.getOwnerDeptId());
        if (!bound.isEmpty()) {
            // 白联（客户联）以首张照片为准；其余照片作为附件保留
            worksheets.attachPhoto(id, bound.get(0), WorksheetStatus.COPY_WHITE, ctx.userId());
        }
        auditWriter.ok("worksheet.bindPhotos", "worksheet", id.toString());
        return view(row);
    }

    // ---------------- 提交 ----------------

    @Transactional
    public WorksheetDtos.WorksheetView submit(UUID id, WorksheetDtos.SubmitRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        WorksheetRow row = worksheets.get(id);
        if (!WorksheetStatus.editable(row.getReviewStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "worksheet",
                    "施工單已提交（" + row.getReviewStatus() + "），請刷新");
        }
        requireEditableBy(row, ctx);
        if (attachmentService.countPhotos(id) == 0) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "photos", "至少需要一張施工照片才可提交");
        }
        if (row.getWorkHours() == null || row.getWorkHours().signum() <= 0) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "workHours", "工時為 0，請先填寫進出場時間");
        }
        UUID clientRequestId = parseUuidOrNull(req.getClientRequestId());
        worksheets.submit(id, ctx.userId(), clientRequestId, row.getVersion());
        WorksheetRow submitted = worksheets.findRaw(id);
        approvalEngine.openSequentialFor(ApprovalNode.AP_7, ApprovalEngine.OBJECT_WORKSHEET, id,
                row.getOrderId(), ApprovalEngine.FLOW_WORKSHEET, (long) submitted.getVersion(),
                "提交施工單 " + row.getSheetNo(), ctx.userId());
        advanceOrderIfAllSubmitted(row.getOrderId(), ctx);
        auditWriter.ok("worksheet.submit", "worksheet", id.toString());
        return view(submitted);
    }

    // ---------------- 审核 / 重开 ----------------

    @Transactional
    public WorksheetDtos.WorksheetView review(UUID id, WorksheetDtos.ReviewRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        WorksheetRow row = worksheets.get(id);
        if (!WorksheetStatus.PENDING.equals(row.getReviewStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "worksheet",
                    "施工單不在待審核狀態（" + row.getReviewStatus() + "）");
        }
        ApprovalDecision decision = parseDecision(req.getDecision());
        var instance = approvalEngine.requireInFlight(ApprovalEngine.OBJECT_WORKSHEET, id,
                ApprovalEngine.FLOW_WORKSHEET, ApprovalNode.AP_7.code());
        UUID taskId = pendingTaskOf(instance.getId());
        approvalService.decide(taskId, decision, req.getNote(), null);
        return view(worksheets.findRaw(id));
    }

    @Transactional
    public WorksheetDtos.WorksheetView reopen(UUID id, WorksheetDtos.ReasonRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        if (!ctx.isAdmin()) {
            throw new BizException(ErrorCode.SEC_NO_PERMISSION, "施工單重開僅限管理者");
        }
        if (req.getReason() == null || req.getReason().isBlank()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "reason", "重開必須填寫原因");
        }
        WorksheetRow row = worksheets.get(id);
        if (!WorksheetStatus.APPROVED.equals(row.getReviewStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "worksheet", "僅審核通過的施工單可重開");
        }
        worksheets.reopen(id, req.getReason(), ctx.userId());
        auditWriter.ok("worksheet.reopen", "worksheet", id.toString());
        return view(worksheets.findRaw(id));
    }

    // ---------------- 查询 ----------------

    public List<WorksheetDtos.WorksheetView> list(String status, String orderId, int page, int size) {
        UUID order = orderId == null || orderId.isBlank() ? null : UUID.fromString(orderId);
        List<WorksheetDtos.WorksheetView> views = new ArrayList<>();
        for (WorksheetRow row : worksheets.search(status, order, page, size)) {
            views.add(view(row));
        }
        return views;
    }

    public long count(String status, String orderId) {
        UUID order = orderId == null || orderId.isBlank() ? null : UUID.fromString(orderId);
        return worksheets.count(status, order);
    }

    public WorksheetDtos.WorksheetView get(UUID id) {
        return view(worksheets.get(id));
    }

    /** 移动端「我的任务」：機手绑定优先，未绑定时看本部门派工。 */
    public List<WorksheetDtos.MobileTaskView> myTasks() {
        ScopeContext ctx = ScopeContextHolder.require();
        UUID operatorId = ctx.operatorId();
        if (ctx.isFieldWorker() && operatorId == null) {
            throw new BizException(ErrorCode.SEC_NO_OPERATOR_BINDING);
        }
        UUID deptId = operatorId == null ? ctx.deptId() : null;
        List<WorksheetDtos.MobileTaskView> views = new ArrayList<>();
        for (MobileTaskRow row : worksheets.myTasks(operatorId, deptId)) {
            WorksheetDtos.MobileTaskView view = new WorksheetDtos.MobileTaskView();
            view.setAssignmentId(row.getAssignmentId().toString());
            view.setOrderId(row.getOrderId().toString());
            view.setOrderNo(row.getOrderNo());
            view.setCustomerName(row.getCustomerName());
            view.setSiteName(row.getSiteName());
            view.setWorkDate(row.getWorkDate());
            view.setTimeFrom(row.getTimeFrom());
            view.setTimeTo(row.getTimeTo());
            view.setPumpNo(row.getPumpNo());
            view.setAssignmentStatus(row.getAssignmentStatus());
            view.setWorksheetId(row.getWorksheetId() == null ? null : row.getWorksheetId().toString());
            view.setSheetNo(row.getWorksheetNo());
            view.setReviewStatus(row.getReviewStatus());
            views.add(view);
        }
        return views;
    }

    /** 材料下拉：全局主数据，任何有材料读权限的角色可用。 */
    public List<WorksheetDtos.MaterialOption> materialOptions() {
        List<WorksheetDtos.MaterialOption> options = new ArrayList<>();
        for (hk.evr.infra.db.entity.MaterialRow material : materials.activeMaterials()) {
            WorksheetDtos.MaterialOption option = new WorksheetDtos.MaterialOption();
            option.setId(material.getId().toString());
            option.setCode(material.getCode());
            option.setName(material.getName());
            option.setUnit(material.getUnit());
            option.setPrice(material.getDefaultPrice());
            options.add(option);
        }
        return options;
    }

    // ---------------- 内部 ----------------

    private void advanceOrderIfAllSubmitted(UUID orderId, ScopeContext ctx) {
        int expected = 0;
        for (AssignmentRow assignment : dispatchRepository.systemByOrder(orderId)) {
            if (!"CANCELLED".equals(assignment.getStatus()) && !"RELEASED".equals(assignment.getStatus())) {
                expected++;
            }
        }
        if (expected > 0 && worksheets.countSubmittedByOrder(orderId) >= expected) {
            advancer.advance(orderId, OrderStatus.READY, OrderStatus.WS_SUBMITTED,
                    OrderAction.WORKSHEET_SUBMIT, ctx);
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

    private void requireEditable(WorksheetRow row) {
        if (!WorksheetStatus.editable(row.getReviewStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "worksheet",
                    "施工單已鎖定（" + row.getReviewStatus() + "），不可修改");
        }
    }

    private void requireEditableBy(WorksheetRow row, ScopeContext ctx) {
        if (ctx.isAdmin()) {
            return;
        }
        boolean owner = ctx.userId().equals(row.getCreatedBy()) || ctx.userId().equals(row.getSubmittedBy());
        boolean deptHead = ctx.isDeptHead() && row.getOwnerDeptId() != null
                && row.getOwnerDeptId().equals(ctx.deptId());
        if (!owner && !deptHead) {
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
    }

    private List<WorksheetMaterialRow> materialRows(List<WorksheetDtos.MaterialInput> inputs, UUID actor) {
        List<WorksheetMaterialRow> rows = new ArrayList<>();
        if (inputs == null) {
            return rows;
        }
        for (WorksheetDtos.MaterialInput input : inputs) {
            if (input.getQty() == null || input.getQty().signum() <= 0) {
                throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "materials", "材料數量必須大於 0");
            }
            var material = materials.material(AttachmentService.parseUuid(input.getMaterialId(), "materialId"));
            WorksheetMaterialRow row = new WorksheetMaterialRow();
            row.setMaterialId(material.getId());
            row.setQty(input.getQty().setScale(2, RoundingMode.HALF_UP));
            row.setUnit(material.getUnit());
            row.setUnitPriceSnapshot(material.getDefaultPrice());
            row.setAmount(input.getQty().multiply(material.getDefaultPrice()).setScale(2, RoundingMode.HALF_UP));
            row.setCreatedBy(actor);
            row.setUpdatedBy(actor);
            rows.add(row);
        }
        return rows;
    }

    /**
     * 工时解析：有进出场则自动算；人工改写必须填原因并留痕。
     */
    private Hours resolveHours(OffsetDateTime checkIn, OffsetDateTime checkOut, PricingRule rule,
                               BigDecimal manualWork, BigDecimal manualOvertime, String adjustReason) {
        BigDecimal auto = null;
        if (checkIn != null && checkOut != null) {
            if (checkOut.isBefore(checkIn)) {
                throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "checkOutAt", "出場時間不可早於進場時間");
            }
            auto = BigDecimal.valueOf(Duration.between(checkIn, checkOut).getSeconds())
                    .divide(BigDecimal.valueOf(3600), 4, RoundingMode.HALF_UP);
        }
        if (manualWork == null && manualOvertime == null) {
            if (auto == null) {
                throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "checkInAt", "請填寫進出場時間或工時");
            }
            PricingEngine.WorkSplit split = new PricingEngine(rule).splitActual(auto);
            return new Hours(split.regularHours(), split.overtimeHours(), false);
        }
        if (auto == null) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "checkInAt", "人工修正工時必須同時填寫進出場時間");
        }
        PricingEngine.WorkSplit split = new PricingEngine(rule).splitActual(auto);
        BigDecimal work = manualWork == null ? split.regularHours() : manualWork;
        BigDecimal overtime = manualOvertime == null ? split.overtimeHours() : manualOvertime;
        if (work.signum() < 0 || overtime.signum() < 0) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "workHours", "工時不可為負");
        }
        work = work.setScale(2, RoundingMode.HALF_UP);
        overtime = overtime.setScale(2, RoundingMode.HALF_UP);
        boolean adjusted = work.compareTo(split.regularHours()) != 0
                || overtime.compareTo(split.overtimeHours()) != 0;
        if (adjusted && (adjustReason == null || adjustReason.isBlank())) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "adjustReason",
                    "人工修正工時必須填寫原因（留痕）");
        }
        return new Hours(work, overtime, adjusted);
    }

    private java.time.LocalDate workDateOf(WorksheetRow row) {
        List<hk.evr.infra.db.entity.OrderRequirementRow> requirements =
                orderRepository.requirements(row.getOrderId());
        return requirements.isEmpty() ? java.time.LocalDate.now() : requirements.get(0).getWorkDate();
    }

    private WorksheetDtos.WorksheetView view(WorksheetRow row) {
        WorksheetDtos.WorksheetView view = new WorksheetDtos.WorksheetView();
        view.setId(row.getId().toString());
        view.setSheetNo(row.getSheetNo());
        view.setOrderId(row.getOrderId() == null ? null : row.getOrderId().toString());
        view.setOrderNo(row.getOrderNo());
        view.setCustomerName(row.getCustomerName());
        view.setSiteName(row.getSiteName());
        view.setAssignmentId(row.getAssignmentId() == null ? null : row.getAssignmentId().toString());
        view.setPumpNo(row.getPumpNo());
        view.setOperatorName(row.getOperatorName());
        view.setPumpModelActual(row.getPumpModelActual());
        view.setCheckInAt(row.getCheckInAt());
        view.setCheckOutAt(row.getCheckOutAt());
        view.setWorkHours(row.getWorkHours());
        view.setOvertimeHours(row.getOvertimeHours());
        view.setAdjusted(row.getIsAdjusted());
        view.setAdjustReason(row.getAdjustReason());
        view.setReviewStatus(row.getReviewStatus());
        view.setRejectReason(row.getRejectReason());
        view.setSubmittedAt(row.getSubmittedAt());
        view.setVersion(row.getVersion());

        List<WorksheetDtos.MaterialView> materialViews = new ArrayList<>();
        for (WorksheetMaterialRow material : worksheets.materials(row.getId())) {
            WorksheetDtos.MaterialView item = new WorksheetDtos.MaterialView();
            item.setMaterialId(material.getMaterialId().toString());
            item.setCode(material.getMaterialCode());
            item.setName(material.getMaterialName());
            item.setQty(material.getQty());
            item.setUnit(material.getUnit());
            item.setUnitPrice(material.getUnitPriceSnapshot());
            item.setAmount(material.getAmount());
            materialViews.add(item);
        }
        view.setMaterials(materialViews);

        List<WorksheetDtos.CopyView> copies = new ArrayList<>();
        for (WorksheetCopyRow copy : worksheets.copies(row.getId())) {
            WorksheetDtos.CopyView item = new WorksheetDtos.CopyView();
            item.setColor(copy.getCopyColor());
            item.setFileId(copy.getFileId() == null ? null : copy.getFileId().toString());
            item.setHandedTo(copy.getHandedTo());
            copies.add(item);
        }
        view.setCopies(copies);

        List<WorksheetDtos.PhotoView> photos = new ArrayList<>();
        for (AttachmentRow photo : attachmentService.photos(row.getId())) {
            WorksheetDtos.PhotoView item = new WorksheetDtos.PhotoView();
            item.setId(photo.getId().toString());
            item.setUrl("/api/v1/files/" + photo.getId() + "/content");
            item.setSha256(photo.getSha256());
            photos.add(item);
        }
        view.setPhotos(photos);
        return view;
    }

    private ApprovalDecision parseDecision(String value) {
        try {
            return ApprovalDecision.valueOf(String.valueOf(value).toUpperCase());
        } catch (IllegalArgumentException e) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "decision", "僅支援 APPROVED / REJECTED");
        }
    }

    private UUID parseUuidOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return AttachmentService.parseUuid(value, "clientRequestId");
    }

    /** 派工可填施工單的状态（派工经四部门确认后才可施工）。 */
    static final class AssignmentStatus {
        private AssignmentStatus() {
        }

        static boolean reportable(String status) {
            return "DEPT_CONFIRMED".equals(status) || "ACTIVE".equals(status) || "DONE".equals(status);
        }
    }

    private static final class Hours {
        private final BigDecimal regular;
        private final BigDecimal overtime;
        private final boolean adjusted;

        private Hours(BigDecimal regular, BigDecimal overtime, boolean adjusted) {
            this.regular = regular;
            this.overtime = overtime;
            this.adjusted = adjusted;
        }
    }
}
