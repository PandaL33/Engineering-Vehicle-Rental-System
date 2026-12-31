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
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.OperatorCandidateRow;
import hk.evr.infra.db.entity.OperatorLicenseRow;
import hk.evr.infra.db.entity.OperatorRow;
import hk.evr.infra.db.entity.OrderRequirementRow;
import hk.evr.infra.db.entity.PumpCandidateRow;
import hk.evr.infra.db.entity.PumpRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.db.entity.SiteRow;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.DepartmentTaskRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.OperatorRepository;
import hk.evr.infra.repository.OrderRepository;
import hk.evr.infra.repository.PumpRepository;
import hk.evr.infra.repository.SiteRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 派工派車（§3.10 占用、§3.11 候选、§4.4 接口、T09/T10/T11）。
 *
 * <p>硬约束一律"服务层判定 + 数据库排他约束兜底"：服务层给出可读的错误码与明细，
 * 并发穿透时由 {@code ex_booking_no_overlap} 拦住并同样翻译成 409（不会静默放行）。
 */
@Service
public class DispatchService {

    private final OrderRepository orderRepository;
    private final DispatchRepository dispatchRepository;
    private final PumpRepository pumpRepository;
    private final OperatorRepository operatorRepository;
    private final SiteRepository siteRepository;
    private final DepartmentRepository departmentRepository;
    private final DepartmentTaskRepository departmentTaskRepository;
    private final BookingService bookingService;
    private final ShortageService shortageService;
    private final ObjectMapper objectMapper;

    @Value("${evr.dispatch.buffer-minutes:30}")
    private int defaultBufferMinutes;

    public DispatchService(OrderRepository orderRepository, DispatchRepository dispatchRepository,
                           PumpRepository pumpRepository, OperatorRepository operatorRepository,
                           SiteRepository siteRepository, DepartmentRepository departmentRepository,
                           DepartmentTaskRepository departmentTaskRepository, BookingService bookingService,
                           ShortageService shortageService, ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.dispatchRepository = dispatchRepository;
        this.pumpRepository = pumpRepository;
        this.operatorRepository = operatorRepository;
        this.siteRepository = siteRepository;
        this.departmentRepository = departmentRepository;
        this.departmentTaskRepository = departmentTaskRepository;
        this.bookingService = bookingService;
        this.shortageService = shortageService;
        this.objectMapper = objectMapper;
    }

    // ---------------- 候选（§3.11） ----------------

    public OrderDtos.CandidateResult candidates(UUID requirementId) {
        OrderRequirementRow requirement = orderRepository.requirementScoped(requirementId);
        RentalOrderRow order = orderRepository.get(requirement.getOrderId());
        SiteRow site = siteRepository.get(order.getSiteId());
        OccupiedRange buffered = buffered(requirement, defaultBufferMinutes, defaultBufferMinutes);

        List<OrderDtos.PumpCandidateView> pumps = new ArrayList<>();
        for (PumpCandidateRow row : pumpRepository.candidates(site.getId(), requirement.getWorkDate(),
                buffered.toPgRange())) {
            pumps.add(toPumpCandidate(row));
        }
        List<OrderDtos.OperatorCandidateView> operators = new ArrayList<>();
        for (OperatorCandidateRow row : operatorRepository.candidates(site.getId(), requirement.getPumpModelId(),
                requirement.getWorkDate(), buffered.toPgRange())) {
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
        v.setInspectionExpiry(row.getInspectionExpiry() == null ? null : row.getInspectionExpiry().toLocalDate());
        List<OrderDtos.CheckView> checks = new ArrayList<>();
        checks.add(check(DispatchConstraint.V01, Boolean.TRUE.equals(row.getOkV01Usable()), null));
        checks.add(check(DispatchConstraint.V02, Boolean.TRUE.equals(row.getOkV02Time()),
                row.getConflictOrderNo() == null ? null : "與訂單 " + row.getConflictOrderNo() + " 重疊"));
        checks.add(check(DispatchConstraint.V03, Boolean.TRUE.equals(row.getOkV03Model()), null));
        checks.add(check(DispatchConstraint.V04, Boolean.TRUE.equals(row.getOkV04Footprint()), null));
        checks.add(check(DispatchConstraint.V05, Boolean.TRUE.equals(row.getOkV05Chassis()), null));
        checks.add(check(DispatchConstraint.V06, Boolean.TRUE.equals(row.getOkV06Inspection()), null));
        v.setChecks(checks);
        v.setUsable(checks.stream().allMatch(OrderDtos.CheckView::isOk));
        v.setNextBusyAt(row.getNextBusyAt());
        v.setConflictOrderNo(row.getConflictOrderNo());
        v.setConflictWindow(row.getConflictWindow());
        return v;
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
        checks.add(check(DispatchConstraint.H01, Boolean.TRUE.equals(row.getOkH01Level()), null));
        checks.add(check(DispatchConstraint.H02, Boolean.TRUE.equals(row.getOkH02Blacklist()), null));
        checks.add(check(DispatchConstraint.H03, Boolean.TRUE.equals(row.getOkH03License()), null));
        checks.add(check(DispatchConstraint.H04, Boolean.TRUE.equals(row.getOkH04Time()), null));
        checks.add(check(DispatchConstraint.H05, Boolean.TRUE.equals(row.getOkH05Status()),
                "AVAILABLE".equals(row.getStatus()) ? null : "狀態 " + row.getStatus()));
        v.setChecks(checks);
        v.setUsable(checks.stream().allMatch(OrderDtos.CheckView::isOk));
        double skill = row.getSkillScore() == null ? 0 : row.getSkillScore().doubleValue();
        double distanceScore = Double.isNaN(distance) ? 0.5 : Math.max(0, 1 - distance / 30.0);
        double levelScore = "BIG".equals(row.getLevel()) ? 1.0 : 0.8;
        v.setScore(Math.round((0.6 * skill + 0.25 * distanceScore + 0.15 * levelScore) * 100) / 100.0);
        return v;
    }

    private OrderDtos.CheckView check(DispatchConstraint c, boolean ok, String reason) {
        return new OrderDtos.CheckView(c.code(), c.label(), ok, ok ? null : reason);
    }

    // ---------------- 派工写入 ----------------

    @Transactional
    public OrderDtos.AssignmentView assign(OrderDtos.AssignRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        UUID requirementId = UUID.fromString(req.getRequirementId());
        OrderRequirementRow requirement = orderRepository.requirementScoped(requirementId);
        RentalOrderRow order = orderRepository.get(requirement.getOrderId());
        if (!OrderStatus.OP_CONFIRMED.equals(order.getStatus()) && !OrderStatus.ASSIGNED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "訂單狀態 " + order.getStatus() + " 不可派工（需 OP_CONFIRMED 或 ASSIGNED）");
        }
        int active = dispatchRepository.countActiveByRequirement(requirementId);
        if (active >= requirement.getPumpQty()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "requirementId", "該需求行已派滿 "
                    + requirement.getPumpQty() + " 台");
        }

        PumpRow pump = pumpRepository.get(UUID.fromString(req.getPumpId()));
        OperatorRow operator = operatorRepository.get(UUID.fromString(req.getOperatorId()));
        SiteRow site = siteRepository.get(order.getSiteId());
        int before = req.getBufferBeforeMin() == null ? defaultBufferMinutes : req.getBufferBeforeMin();
        int after = req.getBufferAfterMin() == null ? defaultBufferMinutes : req.getBufferAfterMin();
        OccupiedRange range = OccupiedRange.of(requirement.getWorkDate(), requirement.getTimeFrom(),
                requirement.getTimeTo(), before, after);

        List<String> overrides = new ArrayList<>();
        evaluateOrThrow(requirement, pump, operator, site, ctx, req.getOverrideReason(), overrides);
        assertSlotFree(pump.getId(), operator.getId(), range);

        int seq = dispatchRepository.maxSeq(requirementId, pump.getId()) + 1;
        AssignmentRow row = new AssignmentRow();
        row.setOrderId(order.getId());
        row.setRequirementId(requirementId);
        row.setOperatorId(operator.getId());
        row.setPumpId(pump.getId());
        row.setBufferBeforeMin(before);
        row.setBufferAfterMin(after);
        row.setWorkDate(requirement.getWorkDate());
        row.setStatus("DRAFT");
        row.setOverrideFlags(toJson(overrides));
        row.setOverrideReason(req.getOverrideReason());
        row.setDeptId(ctx.deptId());
        DepartmentRow ops = departmentRepository.findByCode("OPS");
        row.setOwnerDeptId(ops == null ? ctx.deptId() : ops.getId());
        row.setSeqNo(seq);
        row.setIsRelay(seq > 1);
        AssignmentRow created = dispatchRepository.create(row, ctx.userId());

        UUID pumpBooking = bookingService.holdPump(pump.getId(), range, created.getId(), ctx.userId());
        UUID operatorBooking = bookingService.holdOperator(operator.getId(), range, created.getId(), ctx.userId());
        created.setPumpBookingId(pumpBooking);
        created.setOperatorBookingId(operatorBooking);
        created.setStatus("PENDING_REVIEW");
        dispatchRepository.update(created, ctx.userId());

        afterAssignmentChange(requirement, order, ctx);
        return toAssignmentView(created, true);
    }

    @Transactional
    public OrderDtos.AssignmentView updateAssignment(UUID assignmentId, OrderDtos.AssignUpdateRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        AssignmentRow row = dispatchRepository.get(assignmentId);
        if (!"PENDING_REVIEW".equals(row.getStatus()) && !"DRAFT".equals(row.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "已審核的派工不可改動，請先駁回");
        }
        RentalOrderRow order = orderRepository.get(row.getOrderId());
        OrderRequirementRow requirement = orderRepository.requirementRaw(row.getRequirementId());
        PumpRow pump = pumpRepository.get(req.getPumpId() == null ? row.getPumpId()
                : UUID.fromString(req.getPumpId()));
        OperatorRow operator = operatorRepository.get(req.getOperatorId() == null ? row.getOperatorId()
                : UUID.fromString(req.getOperatorId()));
        SiteRow site = siteRepository.get(order.getSiteId());
        int before = req.getBufferBeforeMin() == null ? row.getBufferBeforeMin() : req.getBufferBeforeMin();
        int after = req.getBufferAfterMin() == null ? row.getBufferAfterMin() : req.getBufferAfterMin();
        OccupiedRange range = OccupiedRange.of(requirement.getWorkDate(), requirement.getTimeFrom(),
                requirement.getTimeTo(), before, after);

        List<String> overrides = new ArrayList<>();
        evaluateOrThrow(requirement, pump, operator, site, ctx, req.getOverrideReason(), overrides);

        // 先释放旧占用再占新时段：同一事务，失败整体回滚（旧占用自动恢复）
        bookingService.releaseAssignment(assignmentId);
        UUID pumpBooking = bookingService.holdPump(pump.getId(), range, assignmentId, ctx.userId());
        UUID operatorBooking = bookingService.holdOperator(operator.getId(), range, assignmentId, ctx.userId());

        row.setPumpId(pump.getId());
        row.setOperatorId(operator.getId());
        row.setPumpBookingId(pumpBooking);
        row.setOperatorBookingId(operatorBooking);
        row.setBufferBeforeMin(before);
        row.setBufferAfterMin(after);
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
        AssignmentRow row = dispatchRepository.get(assignmentId);
        if ("DISPATCHED".equals(row.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "已下發的派工不可直接刪除，請走駁回");
        }
        dispatchRepository.updateStatus(assignmentId, row.getStatus(), "RELEASED", ctx.userId());
        bookingService.releaseAssignment(assignmentId);
        OrderRequirementRow requirement = orderRepository.requirementRaw(row.getRequirementId());
        if (dispatchRepository.countActiveByRequirement(row.getRequirementId()) == 0) {
            if (!OrderStatus.REQ_PENDING.equals(requirement.getStatus())) {
                orderRepository.updateRequirementStatus(requirement.getId(), requirement.getStatus(),
                        OrderStatus.REQ_PENDING);
            }
        }
        RentalOrderRow order = orderRepository.findRaw(row.getOrderId());
        if (order != null && OrderStatus.ASSIGNED.equals(order.getStatus())
                && dispatchRepository.byOrder(order.getId()).stream()
                .allMatch(a -> "RELEASED".equals(a.getStatus()))) {
            orderRepository.updateStatus(order.getId(), OrderStatus.ASSIGNED, OrderStatus.OP_CONFIRMED,
                    order.getOwnerDeptId(), ctx.userId(), order.getVersion());
            orderRepository.addTransition(order.getId(), OrderStatus.ASSIGNED, OrderStatus.OP_CONFIRMED,
                    "CANCEL_ASSIGNMENT", ctx.userId(), ctx.deptCode(), "取消派工", "{}",
                    RequestContext.currentRequestId());
        }
        shortageService.refresh(requirement.getWorkDate());
    }

    // ---------------- T10 / T11 ----------------

    @Transactional
    public List<OrderDtos.AssignmentView> approve(UUID orderId) {
        ScopeContext ctx = ScopeContextHolder.require();
        RentalOrderRow order = orderRepository.get(orderId);
        if (!OrderStatus.ASSIGNED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "僅 ASSIGNED 可審核，當前 "
                    + order.getStatus());
        }
        if (!ctx.isDeptHead()) {
            throw new BizException(ErrorCode.SEC_NO_PERMISSION, "派工審核需部門負責人");
        }
        List<AssignmentRow> assignments = dispatchRepository.byOrder(orderId).stream()
                .filter(a -> !"RELEASED".equals(a.getStatus()) && !"CANCELLED".equals(a.getStatus()))
                .collect(Collectors.toList());
        for (OrderRequirementRow r : orderRepository.requirements(orderId)) {
            if (dispatchRepository.countActiveByRequirement(r.getId()) < r.getPumpQty()) {
                throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "requirementId",
                        "需求行 " + r.getLineNo() + " 尚未派滿（" + r.getPumpQty() + " 台）");
            }
        }
        generateDepartmentTasks(order, assignments, ctx);
        for (AssignmentRow a : assignments) {
            dispatchRepository.updateStatus(a.getId(), a.getStatus(), "DISPATCHED", ctx.userId());
        }
        orderRepository.updateStatus(orderId, OrderStatus.ASSIGNED, OrderStatus.DISPATCHED,
                order.getOwnerDeptId(), ctx.userId(), order.getVersion());
        orderRepository.addTransition(orderId, OrderStatus.ASSIGNED, OrderStatus.DISPATCHED, "DISPATCH_APPROVE",
                ctx.userId(), ctx.deptCode(), null, "{}", RequestContext.currentRequestId());
        return dispatchRepository.byOrder(orderId).stream()
                .filter(a -> !"RELEASED".equals(a.getStatus()) && !"CANCELLED".equals(a.getStatus()))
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
        if (!ctx.isDeptHead()) {
            throw new BizException(ErrorCode.SEC_NO_PERMISSION, "派工駁回需部門負責人");
        }
        for (AssignmentRow a : dispatchRepository.byOrder(orderId)) {
            if ("RELEASED".equals(a.getStatus()) || "CANCELLED".equals(a.getStatus())) {
                continue;
            }
            dispatchRepository.updateStatus(a.getId(), a.getStatus(), "RELEASED", ctx.userId());
            bookingService.releaseAssignment(a.getId());
        }
        for (OrderRequirementRow r : orderRepository.requirements(orderId)) {
            orderRepository.updateRequirementStatus(r.getId(), r.getStatus(), OrderStatus.REQ_PENDING);
        }
        orderRepository.updateStatus(orderId, OrderStatus.ASSIGNED, OrderStatus.OP_CONFIRMED,
                order.getOwnerDeptId(), ctx.userId(), order.getVersion());
        orderRepository.addTransition(orderId, OrderStatus.ASSIGNED, OrderStatus.OP_CONFIRMED, "DISPATCH_REJECT",
                ctx.userId(), ctx.deptCode(), reason, "{}", RequestContext.currentRequestId());
        OrderDtos.OrderView view = new OrderDtos.OrderView();
        view.setId(order.getId());
        view.setOrderNo(order.getOrderNo());
        view.setStatus(OrderStatus.OP_CONFIRMED);
        view.setCustomerId(order.getCustomerId());
        view.setSiteId(order.getSiteId());
        view.setVersion(order.getVersion() + 1);
        return view;
    }

    private void generateDepartmentTasks(RentalOrderRow order, List<AssignmentRow> assignments, ScopeContext ctx) {
        for (AssignmentRow a : assignments) {
            upsertTask(order, a, "TOW", "TOWING", jobPayload(a), ctx);
            upsertTask(order, a, "HOSE", "HOSE", jobPayload(a), ctx);
        }
        upsertTask(order, null, "BLD", "PIPE_INSTALL", orderPayload(order), ctx);
        upsertTask(order, null, "WH", "WAREHOUSE_PREP", orderPayload(order), ctx);
    }

    private void upsertTask(RentalOrderRow order, AssignmentRow a, String deptCode, String taskType,
                            String payload, ScopeContext ctx) {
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

    private void assertSlotFree(UUID pumpId, UUID operatorId, OccupiedRange range) {
        int pumpConflicts = dispatchRepository.countOverlap("PUMP", pumpId, range.toPgRange());
        int operatorConflicts = dispatchRepository.countOverlap("OPERATOR", operatorId, range.toPgRange());
        if (pumpConflicts > 0 || operatorConflicts > 0) {
            String resource = pumpConflicts > 0 ? "泵車" : "機手";
            UUID id = pumpConflicts > 0 ? pumpId : operatorId;
            String type = pumpConflicts > 0 ? "PUMP" : "OPERATOR";
            throw new BizException(ErrorCode.BIZ_409_SLOT_CONFLICT,
                    resource + " 於 " + range.toPgRange() + " 已被佔用",
                    dispatchRepository.conflicts(type, id, range.toPgRange()).stream()
                            .map(c -> new hk.evr.common.errors.FieldDetail("occupied",
                                    String.valueOf(c.get("occupied"))))
                            .collect(Collectors.toList()));
        }
    }

    private void afterAssignmentChange(OrderRequirementRow requirement, RentalOrderRow order, ScopeContext ctx) {
        if (dispatchRepository.countActiveByRequirement(requirement.getId()) >= requirement.getPumpQty()) {
            if (!OrderStatus.REQ_ASSIGNED.equals(requirement.getStatus())) {
                orderRepository.updateRequirementStatus(requirement.getId(), requirement.getStatus(),
                        OrderStatus.REQ_ASSIGNED);
            }
        }
        if (orderRepository.countPendingRequirements(order.getId()) == 0
                && OrderStatus.OP_CONFIRMED.equals(order.getStatus())) {
            orderRepository.updateStatus(order.getId(), OrderStatus.OP_CONFIRMED, OrderStatus.ASSIGNED,
                    order.getOwnerDeptId(), ctx.userId(), order.getVersion());
            orderRepository.addTransition(order.getId(), OrderStatus.OP_CONFIRMED, OrderStatus.ASSIGNED,
                    OrderAction.ASSIGN_SUBMIT.action(), ctx.userId(), ctx.deptCode(),
                    "全部需求行已派工", "{}", RequestContext.currentRequestId());
        }
        shortageService.refresh(requirement.getWorkDate());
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
        AssignmentRow row = dispatchRepository.get(assignmentId);
        operatorRepository.get(UUID.fromString(req.getOperatorId()));
        dispatchRepository.addHoseWorker(assignmentId, UUID.fromString(req.getOperatorId()), req.getWorkHours(),
                ctx.userId());
        return dispatchRepository.hoseWorkers(assignmentId).stream().map(h -> {
            OrderDtos.HoseWorkerView v = new OrderDtos.HoseWorkerView();
            v.setOperatorId(h.getWorkerOperatorId());
            v.setWorkHours(h.getWorkHours());
            return v;
        }).collect(Collectors.toList());
    }

    @Transactional
    public void removeHoseWorker(UUID assignmentId, UUID workerId) {
        dispatchRepository.get(assignmentId);
        dispatchRepository.removeHoseWorker(assignmentId, workerId);
    }

    public List<AssignmentRow> assignmentsOfOrder(UUID orderId) {
        orderRepository.get(orderId);
        return dispatchRepository.byOrder(orderId);
    }

    // ---------------- 工具 ----------------

    private OccupiedRange buffered(OrderRequirementRow r, int before, int after) {
        return OccupiedRange.of(r.getWorkDate(), r.getTimeFrom(), r.getTimeTo(), before, after);
    }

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
