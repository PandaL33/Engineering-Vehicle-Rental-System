package hk.evr.app.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import hk.evr.app.api.dto.OrderDtos;
import hk.evr.common.api.RequestContext;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.domain.dispatch.ConstraintCheck;
import hk.evr.domain.dispatch.DispatchConstraint;
import hk.evr.domain.dispatch.DispatchRules;
import hk.evr.domain.dispatch.OccupiedRange;
import hk.evr.domain.order.OrderAction;
import hk.evr.domain.order.OrderStatus;
import hk.evr.infra.db.entity.ApprovalInboxRow;
import hk.evr.infra.db.entity.ApprovalInstanceRow;
import hk.evr.infra.db.entity.ApprovalTaskRow;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.DictItemRow;
import hk.evr.infra.db.entity.OperatorCandidateRow;
import hk.evr.infra.db.entity.OperatorLicenseRow;
import hk.evr.infra.db.entity.OperatorRow;
import hk.evr.infra.db.entity.OrderRequirementRow;
import hk.evr.infra.db.entity.PumpCandidateRow;
import hk.evr.infra.db.entity.PumpRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.db.entity.SiteRow;
import hk.evr.domain.workflow.ApprovalDecision;
import hk.evr.domain.workflow.ApprovalNode;
import hk.evr.infra.repository.ApprovalInstanceRepository;
import hk.evr.infra.repository.ApprovalTaskRepository;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.DepartmentTaskRepository;
import hk.evr.infra.repository.DictItemRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.OperatorRepository;
import hk.evr.infra.repository.OrderRepository;
import hk.evr.infra.repository.PumpRepository;
import hk.evr.infra.repository.SiteRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 派工派車（§3.10 占用、§3.11 候选、§4.4 接口、T09/T10/T11/T17a/T19）。
 *
 * <p>硬约束一律"服务层判定 + 数据库排他约束兜底"：服务层给出可读的错误码与明细，
 * 并发穿透时由 {@code ex_booking_no_overlap} 拦住并同样翻译成 409（不会静默放行）。
 *
 * <p>缓冲（M-04）由服务端计算：{@code DEFAULT_BUFFER} 字典 → 转场矩阵，
 * 前后单向取大；客户端传入任何缓冲值一律 422（避免前端造出"零缓冲"挤掉转场时间）。
 */
@Service
public class DispatchService {

    private static final int[] RETRY_BACKOFF_MS = {100, 300, 900};

    private final OrderRepository orderRepository;
    private final DispatchRepository dispatchRepository;
    private final PumpRepository pumpRepository;
    private final OperatorRepository operatorRepository;
    private final SiteRepository siteRepository;
    private final DepartmentRepository departmentRepository;
    private final DepartmentTaskRepository departmentTaskRepository;
    private final ApprovalInstanceRepository approvalInstances;
    private final ApprovalTaskRepository approvalTasks;
    private final ApprovalEngine approvalEngine;
    private final ApprovalService approvalService;
    private final ActionGuard actionGuard;
    private final DictItemRepository dictItemRepository;
    private final BookingService bookingService;
    private final ShortageService shortageService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    @Value("${evr.dispatch.buffer-minutes:30}")
    private int configuredBufferMinutes;

    public DispatchService(OrderRepository orderRepository, DispatchRepository dispatchRepository,
                           PumpRepository pumpRepository, OperatorRepository operatorRepository,
                           SiteRepository siteRepository, DepartmentRepository departmentRepository,
                           DepartmentTaskRepository departmentTaskRepository,
                           ApprovalInstanceRepository approvalInstances, ApprovalTaskRepository approvalTasks,
                           ApprovalEngine approvalEngine, ApprovalService approvalService, ActionGuard actionGuard,
                           DictItemRepository dictItemRepository, BookingService bookingService,
                           ShortageService shortageService, ObjectMapper objectMapper,
                           PlatformTransactionManager transactionManager) {
        this.orderRepository = orderRepository;
        this.dispatchRepository = dispatchRepository;
        this.pumpRepository = pumpRepository;
        this.operatorRepository = operatorRepository;
        this.siteRepository = siteRepository;
        this.departmentRepository = departmentRepository;
        this.departmentTaskRepository = departmentTaskRepository;
        this.approvalInstances = approvalInstances;
        this.approvalTasks = approvalTasks;
        this.approvalEngine = approvalEngine;
        this.approvalService = approvalService;
        this.actionGuard = actionGuard;
        this.dictItemRepository = dictItemRepository;
        this.bookingService = bookingService;
        this.shortageService = shortageService;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ---------------- 候选（§3.11） ----------------

    public OrderDtos.CandidateResult candidates(UUID requirementId) {
        OrderRequirementRow requirement = orderRepository.requirementScoped(requirementId);
        RentalOrderRow order = orderRepository.get(requirement.getOrderId());
        SiteRow site = siteRepository.get(order.getSiteId());
        int buffer = defaultBufferMinutes();
        OccupiedRange buffered = OccupiedRange.of(requirement.getWorkDate(), requirement.getTimeFrom(),
                requirement.getTimeTo(), buffer, buffer);
        OccupiedRange raw = OccupiedRange.window(requirement.getWorkDate(), requirement.getTimeFrom(),
                requirement.getTimeTo());

        List<OrderDtos.PumpCandidateView> pumps = new ArrayList<>();
        for (PumpCandidateRow row : pumpRepository.candidates(site.getId(), requirement.getWorkDate(),
                buffered.toPgRange(), raw.toPgRange(), buffer)) {
            pumps.add(toPumpCandidate(row));
        }
        List<OrderDtos.OperatorCandidateView> operators = new ArrayList<>();
        for (OperatorCandidateRow row : operatorRepository.candidates(site.getId(), requirement.getPumpModelId(),
                requirement.getWorkDate(), buffered.toPgRange(), raw.toPgRange(), buffer)) {
            operators.add(toOperatorCandidate(row, site));
        }
        operators.sort(Comparator.comparing(OrderDtos.OperatorCandidateView::isUsable).reversed()
                .thenComparing(OrderDtos.OperatorCandidateView::getScore,
                        Comparator.nullsLast(Comparator.reverseOrder())));
        pumps.sort(Comparator.comparing(OrderDtos.PumpCandidateView::isUsable).reversed()
                .thenComparing(OrderDtos.PumpCandidateView::getPumpNo));

        OrderDtos.CandidateResult result = new OrderDtos.CandidateResult();
        result.setRequirementId(requirementId);
        result.setWorkDate(requirement.getWorkDate());
        result.setWindowStartAt(requirement.getWindowStartAt());
        result.setWindowEndAt(requirement.getWindowEndAt());
        result.setWindowWithBuffer(buffered.toPgRange());
        result.setPumpQty(requirement.getPumpQty());
        result.setPumps(pumps);
        result.setOperators(operators);
        result.setShortageHints(shortageHints(requirement, pumps));
        return result;
    }

    private List<String> shortageHints(OrderRequirementRow requirement, List<OrderDtos.PumpCandidateView> pumps) {
        List<String> hints = new ArrayList<>();
        long usable = pumps.stream().filter(OrderDtos.PumpCandidateView::isUsable).count();
        if (usable < requirement.getPumpQty()) {
            hints.add("泵車不足：需求 " + requirement.getPumpQty() + " 台，可用 " + usable + " 台");
        }
        return hints;
    }

    private OrderDtos.PumpCandidateView toPumpCandidate(PumpCandidateRow row) {
        OrderDtos.PumpCandidateView v = new OrderDtos.PumpCandidateView();
        v.setPumpId(row.getId());
        v.setPumpNo(row.getPumpNo());
        v.setModelName(row.getModelName());
        v.setSizeClass(row.getSizeClass());
        v.setAdminStatus(row.getAdminStatus());
        v.setInspectionExpiry(row.getInspectionExpiry());
        Integer actualGap = toMinutes(row.getActualGapMin());
        String conflictType = conflictTypeOf(row.getRawOverlap(), row.getRequiredGapMin(), actualGap);
        boolean timeOk = conflictType == null;
        List<OrderDtos.CheckView> checks = new ArrayList<>();
        checks.add(check(DispatchConstraint.V01, Boolean.TRUE.equals(row.getOkV01Usable()), null));
        checks.add(check(DispatchConstraint.V02, timeOk, conflictReason(conflictType, row.getConflictOrderNo(),
                row.getRequiredGapMin(), actualGap)));
        checks.add(check(DispatchConstraint.V03, Boolean.TRUE.equals(row.getOkV03Model()), null));
        checks.add(check(DispatchConstraint.V04, Boolean.TRUE.equals(row.getOkV04Footprint()), null));
        checks.add(check(DispatchConstraint.V05, Boolean.TRUE.equals(row.getOkV05Chassis()), null));
        checks.add(check(DispatchConstraint.V06, Boolean.TRUE.equals(row.getOkV06Inspection()), null));
        v.setChecks(checks);
        v.setUsable(checks.stream().allMatch(OrderDtos.CheckView::isOk));
        v.setNextBusyAt(row.getNextBusyAt());
        v.setConflictOrderNo(row.getConflictOrderNo());
        v.setConflictWindow(row.getConflictWindow());
        v.setConflictType(conflictType);
        v.setRequiredGapMin(row.getRequiredGapMin());
        v.setActualGapMin(actualGap);
        return v;
    }

    /**
     * 冲突判定统一走 requiredGapMin：
     * 实重叠 → OVERLAP（硬阻断）；间隔不足 → GAP（默认 409，负责人填原因可放行）；否则无冲突。
     */
    private String conflictTypeOf(Boolean rawOverlap, Integer required, Integer actual) {
        if (Boolean.TRUE.equals(rawOverlap)) {
            return "OVERLAP";
        }
        if (actual != null && required != null && actual < required) {
            return "GAP";
        }
        return null;
    }

    private String conflictReason(String conflictType, String conflictOrderNo, Integer required, Integer actual) {
        if (conflictType == null) {
            return null;
        }
        if ("OVERLAP".equals(conflictType)) {
            return conflictOrderNo == null ? "時間與既有任務重疊" : "與訂單 " + conflictOrderNo + " 時間重疊";
        }
        return "與前後任務間隔不足（需 " + required + " 分鐘，實際 " + actual + " 分鐘）";
    }

    private OrderDtos.OperatorCandidateView toOperatorCandidate(OperatorCandidateRow row, SiteRow site) {
        OrderDtos.OperatorCandidateView v = new OrderDtos.OperatorCandidateView();
        v.setOperatorId(row.getId());
        v.setOperatorNo(row.getOperatorNo());
        v.setName(row.getName());
        v.setLevel(row.getLevel());
        v.setStatus(row.getStatus());
        double distance = haversineKm(site.getGeoLat(), site.getGeoLng(), row.getHomeGeoLat(), row.getHomeGeoLng());
        v.setDistanceKm(Double.isNaN(distance) ? null : Math.round(distance * 10) / 10.0);
        List<OrderDtos.CheckView> checks = new ArrayList<>();
        Integer actualGap = toMinutes(row.getActualGapMin());
        String conflictType = conflictTypeOf(row.getRawOverlap(), row.getRequiredGapMin(), actualGap);
        checks.add(check(DispatchConstraint.H01, Boolean.TRUE.equals(row.getOkH01Level()), null));
        checks.add(check(DispatchConstraint.H02, Boolean.TRUE.equals(row.getOkH02Blacklist()), null));
        checks.add(check(DispatchConstraint.H03, Boolean.TRUE.equals(row.getOkH03License()), null));
        checks.add(check(DispatchConstraint.H04, conflictType == null,
                conflictReason(conflictType, null, row.getRequiredGapMin(), actualGap)));
        checks.add(check(DispatchConstraint.H05, Boolean.TRUE.equals(row.getOkH05Status()),
                "AVAILABLE".equals(row.getStatus()) ? null : "狀態 " + row.getStatus()));
        v.setChecks(checks);
        v.setUsable(checks.stream().allMatch(OrderDtos.CheckView::isOk));
        double skill = row.getSkillScore() == null ? 0 : row.getSkillScore().doubleValue();
        double distanceScore = Double.isNaN(distance) ? 0.5 : Math.max(0, 1 - distance / 30.0);
        double levelScore = "BIG".equals(row.getLevel()) ? 1.0 : 0.8;
        v.setScore(Math.round((0.6 * skill + 0.25 * distanceScore + 0.15 * levelScore) * 100) / 100.0);
        v.setConflictType(conflictType);
        v.setRequiredGapMin(row.getRequiredGapMin());
        v.setActualGapMin(actualGap);
        return v;
    }

    /** 實際間隔（分鐘）取整：候選回應只做提示，真正准入仍由服務端 assertSlotAllowed 判定。 */
    private Integer toMinutes(java.math.BigDecimal value) {
        return value == null ? null : value.setScale(0, java.math.RoundingMode.HALF_UP).intValue();
    }

    private OrderDtos.CheckView check(DispatchConstraint c, boolean ok, String reason) {
        return new OrderDtos.CheckView(c.code(), c.label(), ok, ok ? null : reason);
    }

    // ---------------- 派工写入 ----------------

    /** T09：新增派工。整体事务带 40001/40P01 退避重试（B-06）。 */
    public OrderDtos.AssignmentView assign(OrderDtos.AssignRequest req) {
        rejectClientBuffer(req.getBufferBeforeMin(), req.getBufferAfterMin());
        return executeWithRetry(() -> transactionTemplate.execute(status -> doAssign(req)));
    }

    private OrderDtos.AssignmentView doAssign(OrderDtos.AssignRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        UUID requirementId = UUID.fromString(req.getRequirementId());
        OrderRequirementRow requirement = orderRepository.requirementScoped(requirementId);
        RentalOrderRow order = orderRepository.get(requirement.getOrderId());
        assertRecordable(order);
        if (dispatchRepository.countActiveByRequirement(requirementId) >= requirement.getPumpQty()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "requirementId", "該需求行已派滿 "
                    + requirement.getPumpQty() + " 台");
        }

        PumpRow pump = pumpRepository.get(UUID.fromString(req.getPumpId()));
        OperatorRow operator = operatorRepository.get(UUID.fromString(req.getOperatorId()));
        SiteRow site = siteRepository.get(order.getSiteId());
        Slot slot = planSlot(requirement, site, pump.getId(), operator.getId());

        List<String> overrides = new ArrayList<>();
        evaluateOrThrow(requirement, pump, operator, site, ctx, req.getOverrideReason(), overrides);
        assertSlotAllowed(pump.getId(), operator.getId(), slot, ctx, req.getOverrideReason(), overrides);

        // 需求行级排号锁：max(seq_no)+1 在并发下会撞 uq_assignment_seq
        dispatchRepository.lockRequirementSeq(requirementId);
        int seq = dispatchRepository.maxSeq(requirementId) + 1;
        AssignmentRow row = new AssignmentRow();
        row.setOrderId(order.getId());
        row.setRequirementId(requirementId);
        row.setOperatorId(operator.getId());
        row.setPumpId(pump.getId());
        row.setBufferBeforeMin(slot.before);
        row.setBufferAfterMin(slot.after);
        row.setWorkDate(requirement.getWorkDate());
        row.setStatus("DRAFT");
        row.setOverrideFlags(toJson(overrides));
        row.setOverrideReason(req.getOverrideReason());
        row.setDeptId(ctx.deptId());
        row.setOwnerDeptId(opsDeptId(ctx));
        row.setSeqNo(seq);
        row.setIsRelay(seq > 1);
        row.setRevision(1);
        AssignmentRow created = dispatchRepository.create(row, ctx.userId());

        UUID pumpBooking = bookingService.holdPump(pump.getId(), slot.window, created.getId(), ctx.userId());
        UUID operatorBooking = bookingService.holdOperator(operator.getId(), slot.window, created.getId(),
                ctx.userId());
        created.setPumpBookingId(pumpBooking);
        created.setOperatorBookingId(operatorBooking);
        created.setStatus("PENDING_REVIEW");
        dispatchRepository.update(created, ctx.userId());

        afterAssignmentChange(requirement, order, ctx);
        return toAssignmentView(created, true);
    }

    /** 改派（PATCH）：同事务先释放旧占用再占新时段，失败整体回滚。 */
    public OrderDtos.AssignmentView updateAssignment(UUID assignmentId, OrderDtos.AssignUpdateRequest req) {
        rejectClientBuffer(req.getBufferBeforeMin(), req.getBufferAfterMin());
        return executeWithRetry(() -> transactionTemplate.execute(status -> doUpdateAssignment(assignmentId, req)));
    }

    private OrderDtos.AssignmentView doUpdateAssignment(UUID assignmentId, OrderDtos.AssignUpdateRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        AssignmentRow row = dispatchRepository.findRaw(assignmentId);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        RentalOrderRow order = orderRepository.get(row.getOrderId());
        assertRecordable(order);
        if (!"PENDING_REVIEW".equals(row.getStatus()) && !"DRAFT".equals(row.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "已審核的派工不可改動，請先駁回");
        }
        OrderRequirementRow requirement = orderRepository.requirementRaw(row.getRequirementId());
        PumpRow pump = pumpRepository.get(req.getPumpId() == null ? row.getPumpId()
                : UUID.fromString(req.getPumpId()));
        OperatorRow operator = operatorRepository.get(req.getOperatorId() == null ? row.getOperatorId()
                : UUID.fromString(req.getOperatorId()));
        SiteRow site = siteRepository.get(order.getSiteId());
        Slot slot = planSlot(requirement, site, pump.getId(), operator.getId());

        List<String> overrides = new ArrayList<>();
        evaluateOrThrow(requirement, pump, operator, site, ctx, req.getOverrideReason(), overrides);

        // 先释放自身旧占用，再做准入判定（否则会与自己残留的 booking 冲突；失败整体回滚）
        bookingService.releaseAssignment(assignmentId);
        assertSlotAllowed(pump.getId(), operator.getId(), slot, ctx, req.getOverrideReason(), overrides);

        UUID pumpBooking = bookingService.holdPump(pump.getId(), slot.window, assignmentId, ctx.userId());
        UUID operatorBooking = bookingService.holdOperator(operator.getId(), slot.window, assignmentId,
                ctx.userId());

        row.setPumpId(pump.getId());
        row.setOperatorId(operator.getId());
        row.setPumpBookingId(pumpBooking);
        row.setOperatorBookingId(operatorBooking);
        row.setBufferBeforeMin(slot.before);
        row.setBufferAfterMin(slot.after);
        row.setOverrideFlags(toJson(overrides));
        if (req.getOverrideReason() != null) {
            row.setOverrideReason(req.getOverrideReason());
        }
        if (req.getVersion() != null) {
            row.setVersion(req.getVersion());
        }
        dispatchRepository.update(row, ctx.userId());
        afterAssignmentChange(requirement, order, ctx);
        return toAssignmentView(dispatchRepository.get(assignmentId), true);
    }

    @Transactional
    public void deleteAssignment(UUID assignmentId) {
        ScopeContext ctx = ScopeContextHolder.require();
        AssignmentRow row = dispatchRepository.findRaw(assignmentId);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        RentalOrderRow order = orderRepository.get(row.getOrderId());
        if ("DISPATCHED".equals(row.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "已下發的派工不可直接刪除，請走部門駁回");
        }
        if (hasSubmittedRound(order.getId())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "本輪派工已提交待審核，如需改派請先由負責人駁回");
        }
        dispatchRepository.updateStatus(assignmentId, row.getStatus(), "RELEASED", ctx.userId());
        bookingService.releaseAssignment(assignmentId);
        OrderRequirementRow requirement = orderRepository.requirementRaw(row.getRequirementId());
        if (dispatchRepository.countActiveByRequirement(row.getRequirementId()) == 0
                && !OrderStatus.REQ_PENDING.equals(requirement.getStatus())) {
            orderRepository.updateRequirementStatus(requirement.getId(), requirement.getStatus(),
                    OrderStatus.REQ_PENDING);
        }
        RentalOrderRow current = orderRepository.findRaw(row.getOrderId());
        if (current != null && OrderStatus.ASSIGNED.equals(current.getStatus())
                && dispatchRepository.systemByOrder(current.getId()).stream()
                .allMatch(a -> "RELEASED".equals(a.getStatus()) || "CANCELLED".equals(a.getStatus()))) {
            orderRepository.updateStatus(current.getId(), OrderStatus.ASSIGNED, OrderStatus.OP_CONFIRMED,
                    opsDeptId(ctx), ctx.userId(), current.getVersion());
            // S5→S4 屬「駁回待改派」，用 T11（負責人駁回）動作碼；T19 僅適用 S7 開工前取消
            orderRepository.addTransition(current.getId(), OrderStatus.ASSIGNED, OrderStatus.OP_CONFIRMED,
                    OrderAction.DISPATCH_REJECT.transitionCode(), ctx.userId(), ctx.deptCode(),
                    "取消派工並全部釋放", "{}", RequestContext.currentRequestId());
        }
        shortageService.refresh(requirement.getWorkDate());
    }

    // ---------------- T10 / T11 / T17a ----------------

    @Transactional
    public List<OrderDtos.AssignmentView> approve(UUID orderId) {
        ScopeContext ctx = ScopeContextHolder.require();
        RentalOrderRow order = orderRepository.get(orderId);
        if (!OrderStatus.ASSIGNED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "僅 ASSIGNED 可審核，當前 "
                    + order.getStatus());
        }
        actionGuard.requireDeptHead("派工審核需部門負責人");
        // AP-2 单审实例：审批人按 role 解析到 OPS 负责人，归属由 ActionGuard 判定（B-03）
        ApprovalInstanceRow round = approvalEngine.requireInFlight(ApprovalNode.AP_2, orderId);
        long fingerprint = assignmentFingerprint(orderId);
        if (round.getRevisionSum() != null && round.getRevisionSum() != fingerprint) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "revision",
                    "派工自提交後已被修改（內容指紋已變），請走重新提交（T17a）");
        }
        decideTaskOfInstance(round.getId(), ApprovalDecision.APPROVED, null);

        List<AssignmentRow> assignments = activeAssignments(orderId);
        for (OrderRequirementRow r : orderRepository.requirements(orderId)) {
            if (OrderStatus.REQ_CANCELLED.equals(r.getStatus())) {
                continue;
            }
            if (dispatchRepository.countActiveByRequirement(r.getId()) < r.getPumpQty()) {
                throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "requirementId",
                        "需求行 " + r.getLineNo() + " 尚未派滿（" + r.getPumpQty() + " 台）");
            }
            if (OrderStatus.REQ_PENDING.equals(r.getStatus())) {
                orderRepository.updateRequirementStatus(r.getId(), OrderStatus.REQ_PENDING, OrderStatus.REQ_ASSIGNED);
            }
        }
        // 四部门并行会签：approval_task 每部门一条（判定口径），department_task 只是执行记录
        ApprovalInstanceRow countersign = approvalEngine.openCountersign(ApprovalNode.AP_3_6, orderId,
                round.getRevisionSum(), round.getChangeSummary(), ctx.userId(), round.getRoundNo());
        generateDepartmentTasks(order, assignments, round.getRoundNo(), countersign.getId(), ctx);
        for (AssignmentRow a : assignments) {
            if ("PENDING_REVIEW".equals(a.getStatus()) || "DRAFT".equals(a.getStatus())
                    || "APPROVED".equals(a.getStatus())) {
                dispatchRepository.updateStatus(a.getId(), a.getStatus(), "DISPATCHED", ctx.userId());
            }
        }
        // NB-01：四部门会签期间责任分散在多条任务上，订单不再挂单一待办部门
        orderRepository.updateStatus(orderId, OrderStatus.ASSIGNED, OrderStatus.DISPATCHED,
                null, ctx.userId(), order.getVersion());
        orderRepository.addTransition(orderId, OrderStatus.ASSIGNED, OrderStatus.DISPATCHED,
                OrderAction.DISPATCH_APPROVE.transitionCode(), ctx.userId(), ctx.deptCode(), null,
                jsonValue(roundPayload(round)), RequestContext.currentRequestId());
        return activeAssignments(orderId).stream()
                .map(a -> toAssignmentView(a, true))
                .collect(Collectors.toList());
    }

    @Transactional
    public OrderDtos.OrderView reject(UUID orderId, String reason) {
        ScopeContext ctx = ScopeContextHolder.require();
        RentalOrderRow order = orderRepository.get(orderId);
        if (!OrderStatus.ASSIGNED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "僅 ASSIGNED 可駁回");
        }
        actionGuard.requireDeptHead("派工駁回需部門負責人");
        if (reason == null || reason.isBlank()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "reason", "駁回必須填寫原因");
        }
        ApprovalInstanceRow round = approvalEngine.requireInFlight(ApprovalNode.AP_2, orderId);
        decideTaskOfInstance(round.getId(), ApprovalDecision.REJECTED, reason);
        for (AssignmentRow a : activeAssignments(orderId)) {
            dispatchRepository.updateStatus(a.getId(), a.getStatus(), "RELEASED", ctx.userId());
            bookingService.releaseAssignment(a.getId());
        }
        for (OrderRequirementRow r : orderRepository.requirements(orderId)) {
            if (OrderStatus.REQ_ASSIGNED.equals(r.getStatus())) {
                orderRepository.updateRequirementStatus(r.getId(), OrderStatus.REQ_ASSIGNED, OrderStatus.REQ_PENDING);
            }
        }
        departmentTaskRepository.voidAllByOrderRound(orderId, round.getRoundNo(), ctx.userId());
        orderRepository.updateStatus(orderId, OrderStatus.ASSIGNED, OrderStatus.OP_CONFIRMED,
                opsDeptId(ctx), ctx.userId(), order.getVersion());
        orderRepository.addTransition(orderId, OrderStatus.ASSIGNED, OrderStatus.OP_CONFIRMED,
                OrderAction.DISPATCH_REJECT.transitionCode(), ctx.userId(), ctx.deptCode(), reason,
                jsonValue(roundPayload(round)), RequestContext.currentRequestId());
        OrderDtos.OrderView view = new OrderDtos.OrderView();
        view.setId(order.getId());
        view.setOrderNo(order.getOrderNo());
        view.setStatus(OrderStatus.OP_CONFIRMED);
        view.setCustomerId(order.getCustomerId());
        view.setSiteId(order.getSiteId());
        view.setVersion(order.getVersion() + 1);
        return view;
    }

    /**
     * T17a：四部门驳回后修改派工并重新提交（S5→S5）。
     *
     * <p>守卫：① 上一個輪次必須是被駁回的；② 派工內容指紋必須與該輪提交時不同
     * （機手/泵車/時段/駁喉人數任一變更），禁止原地重提，也不吃「加了再删」的計數把戲；③ 全部非取消需求行仍須派滿。
     */
    @Transactional
    public OrderDtos.ResubmitResult resubmit(UUID orderId, OrderDtos.ResubmitRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        RentalOrderRow order = orderRepository.get(orderId);
        if (!OrderStatus.ASSIGNED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "僅 ASSIGNED（派工待審）可重新提交，當前 " + order.getStatus());
        }
        if (req == null || req.getSummary() == null || req.getSummary().isBlank()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "summary", "重新提交必須填寫變更說明");
        }
        ApprovalInstanceRow last = approvalInstances.latestByOrder(orderId);
        if (last == null || !"REJECTED".equals(last.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "round",
                    "當前沒有被駁回的派工輪次，無需重新提交");
        }
        long fingerprint = assignmentFingerprint(orderId);
        if (last.getRevisionSum() != null && last.getRevisionSum() == fingerprint) {
            throw BizException.of(ErrorCode.BIZ_422_NO_ASSIGNMENT_CHANGE, "assignment",
                    "派工自駁回後無實質變更（機手/泵車/時段/駁喉人數均未改動），不可原地重提");
        }
        // 重跑 3.1/3.2 硬约束（T17a）：修改后的派工必须仍然全部合规
        SiteRow resubmitSite = siteRepository.get(order.getSiteId());
        for (AssignmentRow a : activeAssignments(orderId)) {
            evaluateOrThrow(orderRepository.requirementRaw(a.getRequirementId()),
                    pumpRepository.get(a.getPumpId()), operatorRepository.get(a.getOperatorId()), resubmitSite,
                    ctx, a.getOverrideReason(), new ArrayList<>());
        }
        for (OrderRequirementRow r : orderRepository.requirements(orderId)) {
            if (OrderStatus.REQ_CANCELLED.equals(r.getStatus())) {
                continue;
            }
            if (dispatchRepository.countActiveByRequirement(r.getId()) < r.getPumpQty()) {
                throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "requirementId",
                        "需求行 " + r.getLineNo() + " 尚未派滿（" + r.getPumpQty() + " 台）");
            }
        }
        departmentTaskRepository.voidAllByOrderRound(orderId, last.getRoundNo(), ctx.userId());
        orderRepository.incrementReroute(orderId, ctx.userId());
        ApprovalInstanceRow round = submitRound(orderId, fingerprint, ctx.userId(), req.getSummary());
        orderRepository.addTransition(orderId, OrderStatus.ASSIGNED, OrderStatus.ASSIGNED,
                OrderAction.ASSIGN_RESUBMIT.transitionCode(), ctx.userId(), ctx.deptCode(), req.getSummary(),
                jsonValue(roundPayload(round)), RequestContext.currentRequestId());

        OrderDtos.ResubmitResult result = new OrderDtos.ResubmitResult();
        result.setOrderId(orderId);
        result.setOrderNo(order.getOrderNo());
        result.setStatus(OrderStatus.ASSIGNED);
        result.setRoundNo(round.getRoundNo());
        result.setRevisionSum(fingerprint);
        return result;
    }

    /** 并发重提会撞 uq_instance_round / uq_instance_open，翻译成业务 409 而不是 500。 */
    private ApprovalInstanceRow submitRound(UUID orderId, long fingerprint, UUID actor, String summary) {
        try {
            return approvalEngine.openSequential(ApprovalNode.AP_2, orderId, fingerprint, summary, actor);
        } catch (DataIntegrityViolationException e) {
            if (isUniqueViolation(e)) {
                throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "round",
                        "派工輪次已被其他請求提交，請刷新後重試");
            }
            throw e;
        }
    }

    /** 对实例发起决定：单审实例只有一条任务；取不到说明实例与任务不一致（数据被手工改动）。 */
    private void decideTaskOfInstance(UUID instanceId, ApprovalDecision decision, String note) {
        List<ApprovalInboxRow> rows = approvalTasks.byInstance(instanceId);
        ApprovalInboxRow task = rows.stream().filter(r -> "PENDING".equals(r.getStatus())).findFirst()
                .orElseThrow(() -> BizException.of(ErrorCode.BIZ_409_TASK_ALREADY_DECIDED, "status",
                        "該審批實例沒有待處理任務，請刷新"));
        DecideResult result = approvalService.decide(task.getId(), decision, note, null);
        if (result.needsEscalation()) {
            throw new BizException(ErrorCode.BIZ_409_COUNTERSIGN_ESCALATED);
        }
    }

    private boolean isUniqueViolation(Throwable error) {
        for (Throwable t = error; t != null && t != t.getCause(); t = t.getCause()) {
            if (t instanceof SQLException && "23505".equals(((SQLException) t).getSQLState())) {
                return true;
            }
        }
        return false;
    }

    /** 派工內容指紋（64 位）：需求行 + 泵車 + 機手 + 日期 + 序號 + 駁喉人數，按派工 ID 排序後串接。 */
    private long assignmentFingerprint(UUID orderId) {
        List<AssignmentRow> rows = activeAssignments(orderId);
        rows.sort(Comparator.comparing(AssignmentRow::getId));
        long hash = 1125899906842597L;
        for (AssignmentRow a : rows) {
            String canonical = a.getId() + "|" + a.getRequirementId() + "|" + a.getPumpId() + "|"
                    + a.getOperatorId() + "|" + a.getWorkDate() + "|" + a.getSeqNo() + "|"
                    + dispatchRepository.countHoseWorkers(a.getId());
            for (int i = 0; i < canonical.length(); i++) {
                hash = 31 * hash + canonical.charAt(i);
            }
        }
        return hash;
    }

    private Map<String, Object> roundPayload(ApprovalInstanceRow round) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("roundNo", round.getRoundNo());
        m.put("revisionSum", round.getRevisionSum());
        return m;
    }

    private void generateDepartmentTasks(RentalOrderRow order, List<AssignmentRow> assignments, int roundNo,
                                        UUID approvalInstanceId, ScopeContext ctx) {
        // 部門執行記錄與本次會簽的 approval_task 一一對應（同部門多條執行記錄共用一條審批任務）
        Map<String, UUID> approvalTaskIds = approvalTasks.byInstance(approvalInstanceId).stream()
                .filter(t -> t.getDeptCode() != null)
                .collect(Collectors.toMap(ApprovalInboxRow::getDeptCode, ApprovalInboxRow::getId, (a, b) -> a));
        for (AssignmentRow a : assignments) {
            upsertTask(order, a, "TOW", "TOWING", jobPayload(a), roundNo, ctx, approvalTaskIds.get("TOW"));
            upsertTask(order, a, "HOSE", "HOSE", jobPayload(a), roundNo, ctx, approvalTaskIds.get("HOSE"));
        }
        upsertTask(order, null, "BLD", "PIPE_INSTALL", orderPayload(order), roundNo, ctx,
                approvalTaskIds.get("BLD"));
        upsertTask(order, null, "WH", "WAREHOUSE_PREP", orderPayload(order), roundNo, ctx,
                approvalTaskIds.get("WH"));
    }

    private void upsertTask(RentalOrderRow order, AssignmentRow a, String deptCode, String taskType,
                            String payload, int roundNo, ScopeContext ctx, UUID approvalTaskId) {
        DepartmentRow dept = departmentRepository.findByCode(deptCode);
        if (dept == null) {
            throw new BizException(ErrorCode.BIZ_422_UNKNOWN_DEPARTMENT, "缺少部門配置：" + deptCode);
        }
        hk.evr.infra.db.entity.DepartmentTaskRow task = new hk.evr.infra.db.entity.DepartmentTaskRow();
        task.setOrderId(order.getId());
        task.setAssignmentId(a == null ? null : a.getId());
        task.setDeptCode(deptCode);
        task.setTaskType(taskType);
        task.setPayload(payload);
        task.setDeptId(dept.getId());
        task.setOwnerDeptId(dept.getId());
        task.setRoundNo(roundNo);
        task.setApprovalTaskId(approvalTaskId);
        departmentTaskRepository.upsert(task, ctx.userId());
    }

    private String jobPayload(AssignmentRow a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("assignmentId", a.getId().toString());
        m.put("workDate", a.getWorkDate().toString());
        m.put("pumpId", a.getPumpId().toString());
        return jsonValue(m);
    }

    private String orderPayload(RentalOrderRow order) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderNo", order.getOrderNo());
        m.put("siteId", order.getSiteId().toString());
        return jsonValue(m);
    }

    private String jsonValue(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    // ---------------- 缓冲（M-04） ----------------

    /** 客户端不得传缓冲：一律按字典默认 + 转场矩阵由服务端计算。 */
    private void rejectClientBuffer(Integer bufferBefore, Integer bufferAfter) {
        if (bufferBefore == null && bufferAfter == null) {
            return;
        }
        if ((bufferBefore != null && bufferBefore < 0) || (bufferAfter != null && bufferAfter < 0)) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "bufferBeforeMin", "緩衝時長不可為負數");
        }
        throw BizException.of(ErrorCode.BIZ_422_CLIENT_BUFFER_FORBIDDEN, "bufferBeforeMin",
                "緩衝由服務端按轉場矩陣與默認值計算（單向取大），客戶端不得傳入");
    }

    /**
     * M-04：占用区间只存「原始作業窗口」，前後緩衝作為快照寫入 assignment.buffer_*_min；
     * 緩衝值取「全局默認」與「上一單/下一單地盤轉場耗時」的較大值（單向取大）。
     * 鄰接間距由 {@link #assertSlotAllowed} 另外探測，要求 gap ≥ max(前車 after, 本車 before)，
     * 絕不相加（否則 12:00 結束、12:30 開始的合法間隔會被誤判衝突）。
     */
    private Slot planSlot(OrderRequirementRow requirement, SiteRow site, UUID pumpId, UUID operatorId) {
        int def = defaultBufferMinutes();
        OccupiedRange window = OccupiedRange.window(requirement.getWorkDate(), requirement.getTimeFrom(),
                requirement.getTimeTo());
        String at = window.from().toString();
        int before = Math.max(def, Math.max(
                transferMinutes(dispatchRepository.previousSiteId("PUMP", pumpId, at), site.getId()),
                transferMinutes(dispatchRepository.previousSiteId("OPERATOR", operatorId, at), site.getId())));
        int after = Math.max(def, Math.max(
                transferMinutes(site.getId(), dispatchRepository.nextSiteId("PUMP", pumpId, at)),
                transferMinutes(site.getId(), dispatchRepository.nextSiteId("OPERATOR", operatorId, at))));
        return new Slot(window, before, after);
    }

    /** 缓冲快照 + 原始窗口。 */
    private static final class Slot {
        private final OccupiedRange window;
        private final int before;
        private final int after;

        private Slot(OccupiedRange window, int before, int after) {
            this.window = window;
            this.before = before;
            this.after = after;
        }
    }

    private int transferMinutes(UUID fromSiteId, UUID toSiteId) {
        Integer minutes = siteRepository.transferMinutes(fromSiteId, toSiteId);
        return minutes == null ? 0 : minutes;
    }

    /** DEFAULT_BUFFER 字典优先，缺失时回退配置项。 */
    private int defaultBufferMinutes() {
        for (DictItemRow item : dictItemRepository.byTypeInternal("DEFAULT_BUFFER")) {
            try {
                int value = Integer.parseInt(item.getCode().trim());
                if (value >= 0) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // 字典值不是数字时跳过，最终回退配置
            }
        }
        return configuredBufferMinutes;
    }

    // ---------------- 硬约束 ----------------

    private void evaluateOrThrow(OrderRequirementRow requirement, PumpRow pump, OperatorRow operator, SiteRow site,
                                 ScopeContext ctx, String overrideReason, List<String> overrides) {
        List<ConstraintCheck> checks = new ArrayList<>();
        boolean inspectionRequired = Boolean.TRUE.equals(requirement.getNeedInspection())
                || Boolean.TRUE.equals(site.getRequiresInspection());

        checks.add(DispatchRules.pumpAdminStatus(pump.getAdminStatus()));
        checks.add(DispatchRules.pumpModel(site.getSpecifiedPumpModelId() == null ? null
                : site.getSpecifiedPumpModelId().toString(), pump.getModelId().toString()));
        checks.add(DispatchRules.pumpFootprint(pump.getModelFootprintL(), pump.getModelFootprintW(),
                site.getMaxFootprintL(), site.getMaxFootprintW()));
        checks.add(DispatchRules.pumpChassis(pump.getChassisHeight(), pump.getModelChassisHeight(),
                site.getMaxChassisHeight()));
        checks.add(DispatchRules.pumpInspection(inspectionRequired, pump.getInspectionExpiry(),
                requirement.getWorkDate()));

        checks.add(DispatchRules.operatorLevel(operator.getLevel(), requirement.getSizeClass()));
        checks.add(DispatchRules.operatorStatus(operator.getStatus()));
        List<LocalDate> validTos = operatorRepository.licenses(operator.getId()).stream()
                .map(OperatorLicenseRow::getValidTo).collect(Collectors.toList());
        checks.add(DispatchRules.operatorLicense(inspectionRequired, validTos, requirement.getWorkDate()));

        boolean blacklisted = siteRepository.isBlacklisted(site.getId(), operator.getId());
        boolean blacklistOverridden = false;
        if (blacklisted) {
            boolean canOverride = ctx.isDeptHead() && overrideReason != null && !overrideReason.isBlank();
            if (canOverride) {
                blacklistOverridden = true;
                overrides.add(DispatchConstraint.H02.code());
            } else {
                checks.add(ConstraintCheck.fail(DispatchConstraint.H02,
                        DispatchConstraint.H02.label() + "（需負責人覆蓋並填原因）"));
            }
        } else {
            checks.add(ConstraintCheck.pass(DispatchConstraint.H02));
        }
        if (blacklistOverridden) {
            checks.add(ConstraintCheck.pass(DispatchConstraint.H02));
        }

        List<ConstraintCheck> failed = checks.stream().filter(c -> !c.ok()).collect(Collectors.toList());
        if (!failed.isEmpty()) {
            ConstraintCheck first = failed.get(0);
            List<hk.evr.common.errors.FieldDetail> details = failed.stream()
                    .map(c -> new hk.evr.common.errors.FieldDetail(c.code(), c.reason() == null ? c.label()
                            : c.reason()))
                    .collect(Collectors.toList());
            throw new BizException(ErrorCode.valueOf(DispatchRules.errorCodeFor(first.constraint())),
                    first.code() + " " + first.label() + (first.reason() == null ? "" : "：" + first.reason()),
                    details);
        }
    }

    /**
     * 时段准入（M-04 / §3.10）：
     * <ol>
     *   <li>硬阻断：原窗口与既有占用**实重叠**（数据库 EXCLUDE 兜底同一口径）；</li>
     *   <li>缓冲间距：与相邻占用的 gap 必须 ≥ max(前車 after, 本車 before)（單向取大，不相加），
     *       不足时默认 409；Operation 负责人在填写原因后可放行并留痕 WARN_SLOT_TIGHT。</li>
     * </ol>
     */
    private void assertSlotAllowed(UUID pumpId, UUID operatorId, Slot slot, ScopeContext ctx,
                                   String overrideReason, List<String> overrides) {
        int pumpConflicts = dispatchRepository.countOverlap("PUMP", pumpId, slot.window.toPgRange());
        int operatorConflicts = dispatchRepository.countOverlap("OPERATOR", operatorId,
                slot.window.toPgRange());
        if (pumpConflicts > 0 || operatorConflicts > 0) {
            String resource = pumpConflicts > 0 ? "泵車" : "機手";
            UUID id = pumpConflicts > 0 ? pumpId : operatorId;
            String type = pumpConflicts > 0 ? "PUMP" : "OPERATOR";
            throw new BizException(ErrorCode.BIZ_409_SLOT_CONFLICT,
                    resource + " 於 " + slot.window.toPgRange() + " 已被佔用",
                    dispatchRepository.conflicts(type, id, slot.window.toPgRange()).stream()
                            .map(c -> new hk.evr.common.errors.FieldDetail("occupied",
                                    String.valueOf(c.get("occupied"))))
                            .collect(Collectors.toList()));
        }
        List<String> tight = new ArrayList<>();
        tight.addAll(adjacencyViolations("PUMP", pumpId, slot, "泵車"));
        tight.addAll(adjacencyViolations("OPERATOR", operatorId, slot, "機手"));
        if (tight.isEmpty()) {
            return;
        }
        boolean canOverride = ctx.isDeptHead() && overrideReason != null && !overrideReason.isBlank();
        if (!canOverride) {
            throw new BizException(ErrorCode.BIZ_409_SLOT_CONFLICT, String.join("；", tight),
                    tight.stream().map(t -> new hk.evr.common.errors.FieldDetail("buffer", t))
                            .collect(Collectors.toList()));
        }
        overrides.add("WARN_SLOT_TIGHT");
    }

    /** 前後鄰接間距檢查，返回不足的說明（空表示通過）。 */
    private List<String> adjacencyViolations(String type, UUID resourceId, Slot slot, String label) {
        List<String> violations = new ArrayList<>();
        long from = slot.window.from().getEpochSecond();
        long to = slot.window.to().getEpochSecond();
        Map<String, Object> prev = dispatchRepository.previousAdjacent(type, resourceId, slot.window.toPgRange());
        if (prev != null) {
            long prevEnd = ((Number) prev.get("edge_epoch")).longValue();
            int prevAfter = ((Number) prev.get("buffer_min")).intValue();
            int required = Math.max(prevAfter, slot.before);
            long gap = (from - prevEnd) / 60L;
            if (gap < required) {
                violations.add(label + " 與上一單間隔 " + gap + " 分鐘，不足 max(前車 after " + prevAfter
                        + ", 本車 before " + slot.before + ") = " + required + " 分鐘");
            }
        }
        Map<String, Object> next = dispatchRepository.nextAdjacent(type, resourceId, slot.window.toPgRange());
        if (next != null) {
            long nextStart = ((Number) next.get("edge_epoch")).longValue();
            int nextBefore = ((Number) next.get("buffer_min")).intValue();
            int required = Math.max(slot.after, nextBefore);
            long gap = (nextStart - to) / 60L;
            if (gap < required) {
                violations.add(label + " 與下一單間隔 " + gap + " 分鐘，不足 max(本車 after " + slot.after
                        + ", 後車 before " + nextBefore + ") = " + required + " 分鐘");
            }
        }
        return violations;
    }

    private void afterAssignmentChange(OrderRequirementRow requirement, RentalOrderRow order, ScopeContext ctx) {
        if (dispatchRepository.countActiveByRequirement(requirement.getId()) >= requirement.getPumpQty()
                && !OrderStatus.REQ_ASSIGNED.equals(requirement.getStatus())
                && !OrderStatus.REQ_CANCELLED.equals(requirement.getStatus())) {
            orderRepository.updateRequirementStatus(requirement.getId(), requirement.getStatus(),
                    OrderStatus.REQ_ASSIGNED);
        }
        if (orderRepository.countPendingRequirements(order.getId()) == 0) {
            // 同需求行多車並發時，前一筆事務可能已把訂單推進到 ASSIGNED：重讀避免用過期版本 CAS
            RentalOrderRow fresh = orderRepository.findRaw(order.getId());
            if (fresh != null && OrderStatus.OP_CONFIRMED.equals(fresh.getStatus())) {
                orderRepository.updateStatus(fresh.getId(), OrderStatus.OP_CONFIRMED, OrderStatus.ASSIGNED,
                        opsDeptId(ctx), ctx.userId(), fresh.getVersion());
                orderRepository.addTransition(fresh.getId(), OrderStatus.OP_CONFIRMED, OrderStatus.ASSIGNED,
                        OrderAction.ASSIGN_SUBMIT.transitionCode(), ctx.userId(), ctx.deptCode(),
                        "全部需求行已派工", "{}", RequestContext.currentRequestId());
                // T09：派工提交即开启 AP-2 单审实例（轮次 = 订单最大轮次 + 1）
                submitRound(fresh.getId(), assignmentFingerprint(fresh.getId()), ctx.userId(), "派工提交");
            }
        }
        shortageService.refresh(requirement.getWorkDate());
    }

    // ---------------- 內部 ----------------

    private void assertRecordable(RentalOrderRow order) {
        if (!OrderStatus.OP_CONFIRMED.equals(order.getStatus())
                && !OrderStatus.ASSIGNED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "訂單狀態 " + order.getStatus() + " 不可派工（需 OP_CONFIRMED 或 ASSIGNED）");
        }
        if (hasSubmittedRound(order.getId())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "本輪派工已提交待審核，如需改派請先由負責人駁回（T11/T17）");
        }
    }

    private boolean hasSubmittedRound(UUID orderId) {
        return approvalInstances.hasInFlight(orderId);
    }

    private List<AssignmentRow> activeAssignments(UUID orderId) {
        return dispatchRepository.systemByOrder(orderId).stream()
                .filter(a -> !"RELEASED".equals(a.getStatus()) && !"CANCELLED".equals(a.getStatus()))
                .collect(Collectors.toList());
    }

    private UUID opsDeptId(ScopeContext ctx) {
        DepartmentRow ops = departmentRepository.findByCode("OPS");
        return ops == null ? ctx.deptId() : ops.getId();
    }

    private <T> T executeWithRetry(Supplier<T> action) {
        RuntimeException last = null;
        for (int attempt = 0; attempt < RETRY_BACKOFF_MS.length; attempt++) {
            try {
                return action.get();
            } catch (RuntimeException e) {
                if (!isRetryable(e) || attempt == RETRY_BACKOFF_MS.length - 1) {
                    throw e;
                }
                last = e;
                try {
                    Thread.sleep(RETRY_BACKOFF_MS[attempt]);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
        throw last;
    }

    /** B-06：只有 40001（序列化失败）/ 40P01（死锁）可整事务重试；23P01 属业务冲突不重试。 */
    private boolean isRetryable(Throwable error) {
        for (Throwable t = error; t != null && t != t.getCause(); t = t.getCause()) {
            if (t instanceof SQLException) {
                String state = ((SQLException) t).getSQLState();
                if ("40001".equals(state) || "40P01".equals(state)) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---------------- 映射 ----------------

    public OrderDtos.AssignmentView toAssignmentView(AssignmentRow row, boolean withHoseWorkers) {
        OrderDtos.AssignmentView v = new OrderDtos.AssignmentView();
        v.setId(row.getId());
        v.setOrderId(row.getOrderId());
        v.setOrderNo(row.getOrderNo());
        v.setRequirementId(row.getRequirementId());
        v.setWorkDate(row.getWorkDate());
        v.setWorkStartAt(row.getWorkStartAt());
        v.setWorkEndAt(row.getWorkEndAt());
        v.setOperatorId(row.getOperatorId());
        v.setOperatorName(row.getOperatorName());
        v.setPumpId(row.getPumpId());
        v.setPumpNo(row.getPumpNo());
        v.setStatus(row.getStatus());
        v.setBufferBeforeMin(row.getBufferBeforeMin());
        v.setBufferAfterMin(row.getBufferAfterMin());
        v.setOverrideFlags(parseFlags(row.getOverrideFlags()));
        v.setOverrideReason(row.getOverrideReason());
        v.setSeqNo(row.getSeqNo());
        v.setVersion(row.getVersion());
        if (row.getWorkStartAt() != null) {
            v.setBusyFrom(row.getWorkStartAt().minusMinutes(row.getBufferBeforeMin() == null ? 0
                    : row.getBufferBeforeMin()));
        }
        if (row.getWorkEndAt() != null) {
            v.setBusyTo(row.getWorkEndAt().plusMinutes(row.getBufferAfterMin() == null ? 0
                    : row.getBufferAfterMin()));
        }
        if (withHoseWorkers) {
            v.setHoseWorkers(dispatchRepository.hoseWorkers(row.getId()).stream().map(h -> {
                OrderDtos.HoseWorkerView hv = new OrderDtos.HoseWorkerView();
                hv.setOperatorId(h.getWorkerOperatorId());
                hv.setWorkHours(h.getWorkHours());
                return hv;
            }).collect(Collectors.toList()));
        } else {
            v.setHoseWorkers(new ArrayList<>());
        }
        return v;
    }

    // ---------------- 駁喉工 ----------------

    @Transactional
    public List<OrderDtos.HoseWorkerView> addHoseWorker(UUID assignmentId, OrderDtos.HoseWorkerCreate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        AssignmentRow row = requireVisibleAssignment(assignmentId);
        operatorRepository.get(UUID.fromString(req.getOperatorId()));
        try {
            dispatchRepository.addHoseWorker(assignmentId, UUID.fromString(req.getOperatorId()),
                    req.getWorkHours(), ctx.userId());
        } catch (DataIntegrityViolationException e) {
            // 重複實派撞 uq_assignment_hose_worker（23505）：翻譯成業務錯誤而非 500
            if (isUniqueViolation(e)) {
                throw BizException.of(ErrorCode.BIZ_409_DUPLICATE, "operatorId",
                        "該駁喉工已實派到此條派工，請勿重複添加");
            }
            throw e;
        }
        // AC-25：駁喉人數變更屬派工實質變更，必須推進修訂號
        dispatchRepository.bumpRevision(row.getId(), ctx.userId());
        return hoseWorkers(assignmentId);
    }

    @Transactional
    public void removeHoseWorker(UUID assignmentId, UUID workerId) {
        ScopeContext ctx = ScopeContextHolder.require();
        AssignmentRow row = requireVisibleAssignment(assignmentId);
        dispatchRepository.removeHoseWorker(assignmentId, workerId);
        dispatchRepository.bumpRevision(row.getId(), ctx.userId());
    }

    /** 派工归属 Operation，散喉部没有 dispatch:read：改为按订单可见性校验（越权 403/404）。 */
    private AssignmentRow requireVisibleAssignment(UUID assignmentId) {
        AssignmentRow row = dispatchRepository.findRaw(assignmentId);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        orderRepository.get(row.getOrderId());
        return row;
    }

    private List<OrderDtos.HoseWorkerView> hoseWorkers(UUID assignmentId) {
        return dispatchRepository.hoseWorkers(assignmentId).stream().map(h -> {
            OrderDtos.HoseWorkerView v = new OrderDtos.HoseWorkerView();
            v.setOperatorId(h.getWorkerOperatorId());
            v.setWorkHours(h.getWorkHours());
            return v;
        }).collect(Collectors.toList());
    }

    public List<AssignmentRow> assignmentsOfOrder(UUID orderId) {
        orderRepository.get(orderId);
        return dispatchRepository.systemByOrder(orderId);
    }

    // ---------------- 工具 ----------------

    private String toJson(List<String> flags) {
        try {
            return objectMapper.writeValueAsString(flags);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private List<String> parseFlags(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {
            });
        } catch (JsonProcessingException e) {
            return new ArrayList<>(Arrays.asList(json.replace("[", "").replace("]", "")
                    .replace("\"", "").split(",")));
        }
    }

    private double haversineKm(BigDecimal lat1, BigDecimal lng1, BigDecimal lat2, BigDecimal lng2) {
        if (lat1 == null || lng1 == null || lat2 == null || lng2 == null) {
            return Double.NaN;
        }
        double r = 6371.0;
        double dLat = Math.toRadians(lat2.doubleValue() - lat1.doubleValue());
        double dLng = Math.toRadians(lng2.doubleValue() - lng1.doubleValue());
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1.doubleValue())) * Math.cos(Math.toRadians(lat2.doubleValue()))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
