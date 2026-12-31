package hk.evr.app.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import hk.evr.app.api.dto.OrderDtos;
import hk.evr.common.api.RequestContext;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.domain.dispatch.OccupiedRange;
import hk.evr.domain.order.OrderAction;
import hk.evr.domain.order.OrderFsm;
import hk.evr.domain.order.OrderStatus;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.CustomerRow;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.OrderRequirementRow;
import hk.evr.infra.db.entity.OrderStateTransitionRow;
import hk.evr.infra.db.entity.PumpModelRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.db.entity.SiteRow;
import hk.evr.infra.repository.ApprovalInstanceRepository;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.DepartmentTaskRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.OrderRepository;
import hk.evr.infra.repository.PumpRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** 订单聚合：录入、确认、改期、取消与状态流水（§4.3、§6.1 T06–T08）。 */
@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final CustomerService customerService;
    private final SiteService siteService;
    private final PumpRepository pumpRepository;
    private final DepartmentRepository departmentRepository;
    private final DepartmentTaskRepository departmentTaskRepository;
    private final DispatchRepository dispatchRepository;
    private final ApprovalInstanceRepository approvalInstances;
    private final BookingService bookingService;
    private final ShortageService shortageService;
    private final ObjectMapper objectMapper;

    public OrderService(OrderRepository orderRepository, CustomerService customerService, SiteService siteService,
                        PumpRepository pumpRepository, DepartmentRepository departmentRepository,
                        DepartmentTaskRepository departmentTaskRepository, DispatchRepository dispatchRepository,
                        ApprovalInstanceRepository approvalInstances, BookingService bookingService,
                        ShortageService shortageService, ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.customerService = customerService;
        this.siteService = siteService;
        this.pumpRepository = pumpRepository;
        this.departmentRepository = departmentRepository;
        this.departmentTaskRepository = departmentTaskRepository;
        this.dispatchRepository = dispatchRepository;
        this.approvalInstances = approvalInstances;
        this.bookingService = bookingService;
        this.shortageService = shortageService;
        this.objectMapper = objectMapper;
    }

    // ---------------- 查询 ----------------

    public List<OrderDtos.OrderView> list(String status, UUID customerId, String q, LocalDate dateFrom,
                                          LocalDate dateTo, int page, int size) {
        return orderRepository.search(status, customerId, q, dateFrom, dateTo, page, size).stream()
                .map(row -> toView(row, false)).collect(Collectors.toList());
    }

    public long count(String status, UUID customerId, String q, LocalDate dateFrom, LocalDate dateTo) {
        return orderRepository.count(status, customerId, q, dateFrom, dateTo);
    }

    public OrderDtos.OrderView get(UUID id) {
        RentalOrderRow row = orderRepository.get(id);
        OrderDtos.OrderView view = toView(row, true);
        Map<UUID, Integer> assigned = new LinkedHashMap<>();
        // 派工歸屬 Operation：訂單詳情對四部門/財務可讀，可見性由訂單本身校驗，不再要求 dispatch:read
        for (AssignmentRow a : dispatchRepository.systemByOrder(id)) {
            if (!"RELEASED".equals(a.getStatus()) && !"CANCELLED".equals(a.getStatus())) {
                assigned.merge(a.getRequirementId(), 1, Integer::sum);
            }
        }
        for (OrderDtos.RequirementView r : view.getRequirements()) {
            r.setAssignedCount(assigned.getOrDefault(r.getId(), 0));
            r.setRequiredCount(r.getPumpQty() == null ? 0 : r.getPumpQty());
        }
        return view;
    }

    public List<OrderDtos.TransitionView> history(UUID id) {
        return orderRepository.transitions(id).stream().map(t -> {
            OrderDtos.TransitionView v = new OrderDtos.TransitionView();
            v.setFromStatus(t.getFromStatus());
            v.setToStatus(t.getToStatus());
            v.setActionCode(t.getActionCode());
            v.setActorDept(t.getActorDept());
            v.setReason(t.getReason());
            v.setCreatedAt(t.getCreatedAt());
            return v;
        }).collect(Collectors.toList());
    }

    // ---------------- 录入与编辑 ----------------

    @Transactional
    public OrderDtos.OrderView create(OrderDtos.CreateRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        CustomerRow customer = customerService.requireVisible(UUID.fromString(req.getCustomerId()));
        SiteRow site = siteService.requireVisible(UUID.fromString(req.getSiteId()));
        if (!site.getCustomerId().equals(customer.getId())) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "siteId", "地盤不屬於該客戶");
        }

        RentalOrderRow order = new RentalOrderRow();
        order.setOrderNo(orderRepository.nextOrderNo());
        order.setCustomerId(customer.getId());
        order.setSiteId(site.getId());
        order.setSupervisorName(req.getSupervisorName() != null ? req.getSupervisorName() : site.getSupervisorName());
        order.setSupervisorPhone(req.getSupervisorPhone() != null ? req.getSupervisorPhone() : site.getSupervisorPhone());
        order.setSource(req.getSource() == null ? "PHONE" : req.getSource());
        order.setStatus(OrderStatus.OP_CONFIRMING);
        order.setIsUrgent(Boolean.TRUE.equals(req.getIsUrgent()));
        order.setRemark(req.getRemark());
        order.setRawMessage(req.getRawMessage());
        order.setDeptId(ctx.deptId());
        DepartmentRow ops = departmentRepository.findByCode("OPS");
        order.setOwnerDeptId(ops == null ? ctx.deptId() : ops.getId());
        RentalOrderRow created = orderRepository.create(order, ctx.userId());
        orderRepository.addTransition(created.getId(), null, OrderStatus.OP_CONFIRMING, "T01", ctx.userId(),
                ctx.deptCode(), "業務部錄入訂單", "{}", RequestContext.currentRequestId());

        java.util.Set<LocalDate> shortageDates = new java.util.LinkedHashSet<>();
        int lineNo = 1;
        for (OrderDtos.RequirementInput in : req.getRequirements()) {
            PumpModelRow model = pumpRepository.model(UUID.fromString(in.getPumpModelId()));
            OccupiedRange window = OccupiedRange.window(in.getWorkDate(), in.getTimeFrom(), in.getTimeTo());
            OrderRequirementRow r = new OrderRequirementRow();
            r.setOrderId(created.getId());
            r.setLineNo(lineNo++);
            r.setWorkDate(in.getWorkDate());
            r.setTimeFrom(in.getTimeFrom());
            r.setTimeTo(in.getTimeTo());
            r.setWindowStartAt(window.from().atZone(OccupiedRange.HONG_KONG).toOffsetDateTime());
            r.setWindowEndAt(window.to().atZone(OccupiedRange.HONG_KONG).toOffsetDateTime());
            r.setPumpModelId(model.getId());
            r.setSizeClass(model.getSizeClass());
            r.setPumpQty(in.getPumpQty() == null ? 1 : in.getPumpQty());
            r.setHoseWorkerQty(in.getHoseWorkerQty() == null ? site.getDefaultHoseWorkers() : in.getHoseWorkerQty());
            r.setNeedInspection(in.getNeedInspection() != null ? in.getNeedInspection()
                    : Boolean.TRUE.equals(site.getRequiresInspection()));
            r.setRemark(in.getRemark());
            r.setStatus(OrderStatus.REQ_PENDING);
            orderRepository.addRequirement(r, ctx.userId());
            shortageDates.add(in.getWorkDate());
        }
        // 缺口重算按日期去重，避免同一单多需求行重复整日重算
        for (LocalDate date : shortageDates) {
            shortageService.refresh(date);
        }
        return get(created.getId());
    }

    @Transactional
    public OrderDtos.OrderView update(UUID id, OrderDtos.UpdateRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        RentalOrderRow row = orderRepository.get(id);
        requireStatus(row, OrderStatus.OP_CONFIRMING, OrderStatus.OP_CONFIRMED);
        if (req.getSupervisorName() != null) {
            row.setSupervisorName(req.getSupervisorName());
        }
        if (req.getSupervisorPhone() != null) {
            row.setSupervisorPhone(req.getSupervisorPhone());
        }
        if (req.getIsUrgent() != null) {
            row.setIsUrgent(req.getIsUrgent());
        }
        if (req.getRemark() != null) {
            row.setRemark(req.getRemark());
        }
        if (req.getVersion() != null) {
            row.setVersion(req.getVersion());
        }
        orderRepository.update(row, ctx.userId());
        return get(id);
    }

    /** 需求行改期（T08）：仅未派工时允许，重算权威窗口。 */
    @Transactional
    public OrderDtos.OrderView updateRequirement(UUID orderId, UUID requirementId, OrderDtos.RequirementUpdate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        RentalOrderRow order = orderRepository.get(orderId);
        requireStatus(order, OrderStatus.OP_CONFIRMING);
        OrderRequirementRow r = orderRepository.requirementScoped(requirementId);
        if (!r.getOrderId().equals(orderId)) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (dispatchRepository.countActiveByRequirement(requirementId) > 0) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "已有派工，需先取消派工再改期");
        }
        LocalDate workDate = req.getWorkDate() == null ? r.getWorkDate() : req.getWorkDate();
        java.time.LocalTime from = req.getTimeFrom() == null ? r.getTimeFrom() : req.getTimeFrom();
        java.time.LocalTime to = req.getTimeTo() == null ? r.getTimeTo() : req.getTimeTo();
        OccupiedRange window = OccupiedRange.window(workDate, from, to);
        r.setWorkDate(workDate);
        r.setTimeFrom(from);
        r.setTimeTo(to);
        r.setWindowStartAt(window.from().atZone(OccupiedRange.HONG_KONG).toOffsetDateTime());
        r.setWindowEndAt(window.to().atZone(OccupiedRange.HONG_KONG).toOffsetDateTime());
        if (req.getPumpQty() != null) {
            r.setPumpQty(req.getPumpQty());
        }
        if (req.getHoseWorkerQty() != null) {
            r.setHoseWorkerQty(req.getHoseWorkerQty());
        }
        if (req.getNeedInspection() != null) {
            r.setNeedInspection(req.getNeedInspection());
        }
        if (req.getRemark() != null) {
            r.setRemark(req.getRemark());
        }
        if (req.getVersion() != null) {
            r.setVersion(req.getVersion());
        }
        orderRepository.updateRequirement(r, ctx.userId());
        orderRepository.addTransition(orderId, order.getStatus(), order.getStatus(),
                OrderAction.RESCHEDULE.transitionCode(), ctx.userId(), ctx.deptCode(), "需求行改期：" + workDate,
                "{}", RequestContext.currentRequestId());
        shortageService.refresh(workDate);
        return get(orderId);
    }

    // ---------------- 状态流转 ----------------

    @Transactional
    public OrderDtos.OrderView transition(UUID id, OrderDtos.TransitionRequest req) {
        OrderAction action = OrderFsm.byAction(req.getAction())
                .orElseThrow(() -> BizException.of(ErrorCode.BIZ_422_VALIDATION, "action", "未知動作"));
        if (action == OrderAction.CONFIRM_CALL) {
            return confirmCall(id, new OrderDtos.ConfirmCallRequest());
        }
        if (action == OrderAction.CANCEL) {
            OrderDtos.CancelRequest cancel = new OrderDtos.CancelRequest();
            cancel.setReason(req.getReason() == null ? "未填原因" : req.getReason());
            return cancel(id, cancel);
        }
        throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "action",
                "該動作請走對應端點（派工/審核/部門任務）");
    }

    @Transactional
    public OrderDtos.OrderView confirmCall(UUID id, OrderDtos.ConfirmCallRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        RentalOrderRow row = orderRepository.get(id);
        requireAllowed(OrderAction.CONFIRM_CALL, row.getStatus());
        orderRepository.updateStatus(id, row.getStatus(), OrderAction.CONFIRM_CALL.to(), row.getOwnerDeptId(),
                ctx.userId(), row.getVersion());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("callAt", req.getCallAt() == null ? null : req.getCallAt().toString());
        payload.put("supervisor", req.getSupervisor());
        payload.put("conclusion", req.getConclusion());
        orderRepository.addTransition(id, row.getStatus(), OrderAction.CONFIRM_CALL.to(),
                OrderAction.CONFIRM_CALL.transitionCode(), ctx.userId(), ctx.deptCode(), req.getReason(),
                toJson(payload), RequestContext.currentRequestId());
        return get(id);
    }

    @Transactional
    public OrderDtos.OrderView cancel(UUID id, OrderDtos.CancelRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        RentalOrderRow row = orderRepository.get(id);
        requireAllowed(OrderAction.CANCEL, row.getStatus());

        for (AssignmentRow a : dispatchRepository.byOrder(id)) {
            if ("RELEASED".equals(a.getStatus()) || "CANCELLED".equals(a.getStatus())) {
                continue;
            }
            // 先改状态再释放占用：触发器要求非 RELEASED 状态必须持有有效 booking
            dispatchRepository.updateStatus(a.getId(), a.getStatus(), "RELEASED", ctx.userId());
            bookingService.releaseAssignment(a.getId());
        }
        java.util.Set<LocalDate> shortageDates = new java.util.LinkedHashSet<>();
        for (OrderRequirementRow r : orderRepository.requirements(id)) {
            orderRepository.updateRequirementStatus(r.getId(), r.getStatus(), OrderStatus.REQ_CANCELLED);
            shortageDates.add(r.getWorkDate());
        }
        departmentTaskRepository.cancelByOrder(id, ctx.userId());
        approvalInstances.cancelInFlight(id, req.getReason(), ctx.userId());
        orderRepository.cancel(id, row.getStatus(), req.getReason(), ctx.userName(), ctx.userId(), row.getVersion());
        // T19：S7 開工前取消；其餘狀態走 T07
        String actionCode = OrderStatus.READY.equals(row.getStatus())
                ? "T19" : OrderAction.CANCEL.transitionCode();
        orderRepository.addTransition(id, row.getStatus(), OrderStatus.CANCELLED, actionCode, ctx.userId(),
                ctx.deptCode(), req.getReason(), "{}", RequestContext.currentRequestId());
        for (LocalDate date : shortageDates) {
            shortageService.refresh(date);
        }
        return get(id);
    }

    // ---------------- 内部 ----------------

    public void requireAllowed(OrderAction action, String status) {
        if (!action.allowedFrom(status)) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "訂單當前狀態 " + status + " 不允許 " + action.transitionCode() + "/" + action.action()
                            + "，允許起始狀態：" + action.from());
        }
    }

    private void requireStatus(RentalOrderRow row, String... allowed) {
        if (!Arrays.asList(allowed).contains(row.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "訂單狀態 " + row.getStatus() + " 不允許此操作");
        }
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    private OrderDtos.OrderView toView(RentalOrderRow row, boolean withRequirements) {
        OrderDtos.OrderView v = new OrderDtos.OrderView();
        v.setId(row.getId());
        v.setOrderNo(row.getOrderNo());
        v.setStatus(row.getStatus());
        v.setCustomerId(row.getCustomerId());
        v.setCustomerName(row.getCustomerName());
        v.setSiteId(row.getSiteId());
        v.setSiteName(row.getSiteName());
        v.setSupervisorName(row.getSupervisorName());
        v.setSupervisorPhone(row.getSupervisorPhone());
        v.setSource(row.getSource());
        v.setIsUrgent(row.getIsUrgent());
        v.setRemark(row.getRemark());
        v.setDeptId(row.getDeptId());
        v.setOwnerDeptId(row.getOwnerDeptId());
        v.setCreatedAt(row.getCreatedAt());
        v.setVersion(row.getVersion());
        if (withRequirements) {
            List<OrderDtos.RequirementView> list = new ArrayList<>();
            for (OrderRequirementRow r : orderRepository.requirements(row.getId())) {
                OrderDtos.RequirementView rv = new OrderDtos.RequirementView();
                rv.setId(r.getId());
                rv.setLineNo(r.getLineNo());
                rv.setWorkDate(r.getWorkDate());
                rv.setTimeFrom(r.getTimeFrom());
                rv.setTimeTo(r.getTimeTo());
                rv.setWindowStartAt(r.getWindowStartAt());
                rv.setWindowEndAt(r.getWindowEndAt());
                rv.setPumpModelId(r.getPumpModelId());
                rv.setPumpModelName(r.getPumpModelName());
                rv.setSizeClass(r.getSizeClass());
                rv.setPumpQty(r.getPumpQty());
                rv.setHoseWorkerQty(r.getHoseWorkerQty());
                rv.setNeedInspection(r.getNeedInspection());
                rv.setStatus(r.getStatus());
                rv.setRemark(r.getRemark());
                rv.setVersion(r.getVersion());
                rv.setRequiredCount(r.getPumpQty() == null ? 0 : r.getPumpQty());
                list.add(rv);
            }
            v.setRequirements(list);
        } else {
            v.setRequirements(Collections.emptyList());
        }
        return v;
    }
}
