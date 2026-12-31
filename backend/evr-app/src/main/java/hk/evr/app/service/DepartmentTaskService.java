package hk.evr.app.service;

import hk.evr.app.api.dto.OrderDtos;
import hk.evr.common.api.RequestContext;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.domain.dispatch.DispatchConstraint;
import hk.evr.domain.order.OrderAction;
import hk.evr.domain.order.OrderStatus;
import hk.evr.infra.db.entity.ApprovalInstanceRow;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.DepartmentTaskRow;
import hk.evr.infra.db.entity.OrderRequirementRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.repository.ApprovalRepository;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.DepartmentTaskRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 四部门会签（§4.5 / T12–T17）：安排 → 负责人确认；任一部门驳回即整体退回派工。
 *
 * <p>关键口径（复审阻断项）：
 * <ul>
 *   <li>派工与订单聚合必须走"系统读"：TOW/BLD/HOSE/WH 没有 {@code dispatch:read}，
 *       可见性由本部门任务与订单本身保证，不能再用部门交项把结果集收窄成空；</li>
 *   <li>会签计数按 {@code round_no} 统计**全部部门**任务，不能按 {@code owner_dept_id} 收窄；</li>
 *   <li>任一部門駁回需把本輪全部任務（含已確認）作廢，並關閉當前審批輪次。</li>
 * </ul>
 */
@Service
public class DepartmentTaskService {

    private final DepartmentTaskRepository taskRepository;
    private final OrderRepository orderRepository;
    private final DispatchRepository dispatchRepository;
    private final DepartmentRepository departmentRepository;
    private final ApprovalRepository approvalRepository;

    public DepartmentTaskService(DepartmentTaskRepository taskRepository, OrderRepository orderRepository,
                                 DispatchRepository dispatchRepository, DepartmentRepository departmentRepository,
                                 ApprovalRepository approvalRepository) {
        this.taskRepository = taskRepository;
        this.orderRepository = orderRepository;
        this.dispatchRepository = dispatchRepository;
        this.departmentRepository = departmentRepository;
        this.approvalRepository = approvalRepository;
    }

    public List<OrderDtos.TaskView> list(String deptCode, String status, UUID orderId, LocalDate workDate,
                                         int page, int size) {
        return taskRepository.search(deptCode, status, orderId, workDate, page, size).stream()
                .map(this::toView).collect(Collectors.toList());
    }

    public long count(String deptCode, String status, UUID orderId, LocalDate workDate) {
        return taskRepository.count(deptCode, status, orderId, workDate);
    }

    public OrderDtos.TaskView get(UUID id) {
        return toView(taskRepository.get(id));
    }

    /**
     * 当前轮次的任务：Operation（派工归属方）与管理者看全部部门（跟踪会签进度），
     * 四部门成员只看本部门（NB-01 部门隔离）。
     */
    public List<OrderDtos.TaskView> byOrder(UUID orderId) {
        orderRepository.get(orderId);
        ScopeContext ctx = ScopeContextHolder.require();
        int roundNo = currentRoundNo(orderId);
        List<DepartmentTaskRow> rows = ctx.isAdmin() || "OPS".equals(ctx.deptCode())
                ? taskRepository.byOrderRound(orderId, roundNo)
                : taskRepository.byOrderRoundScoped(orderId, roundNo);
        return rows.stream().map(this::toView).collect(Collectors.toList());
    }

    @Transactional
    public OrderDtos.TaskView update(UUID id, OrderDtos.TaskUpdateRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        DepartmentTaskRow task = taskRepository.get(id);
        assertOwnDept(task, ctx);
        if (!"PENDING".equals(task.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "任務已處理，不可再修改");
        }
        taskRepository.updatePayload(id, req.getPlannedAt(), req.getPayload() == null ? task.getPayload()
                : req.getPayload(), ctx.userId(), req.getVersion() == null ? task.getVersion() : req.getVersion());
        return get(id);
    }

    @Transactional
    public OrderDtos.TaskView confirm(UUID id) {
        ScopeContext ctx = ScopeContextHolder.require();
        DepartmentTaskRow task = taskRepository.get(id);
        assertOwnDept(task, ctx);
        if (!ctx.isDeptHead()) {
            throw new BizException(ErrorCode.SEC_NO_PERMISSION, "部門確認需部門負責人");
        }
        RentalOrderRow order = orderRepository.get(task.getOrderId());
        if (!OrderStatus.DISPATCHED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "訂單狀態 " + order.getStatus() + " 不可部門確認");
        }
        int roundNo = roundOf(task);
        if ("TOWING".equals(task.getTaskType()) && task.getPlannedAt() != null) {
            // X-06：与整张订单最早作业开始比较（不含已取消需求行）
            java.time.OffsetDateTime windowStart = orderRepository.earliestWindowStart(order.getId());
            if (windowStart != null && task.getPlannedAt().isAfter(windowStart)) {
                throw BizException.of(ErrorCode.BIZ_422_X06_TOW_TIME_CONFLICT, "plannedAt",
                        "拖車時間 " + task.getPlannedAt() + " 晚於作業開始 " + windowStart);
            }
        }
        if ("HOSE".equals(task.getTaskType()) && task.getAssignmentId() != null) {
            AssignmentRow assignment = dispatchRepository.findRaw(task.getAssignmentId());
            OrderRequirementRow requirement = orderRepository.requirementRaw(assignment.getRequirementId());
            int actual = dispatchRepository.countHoseWorkers(assignment.getId());
            if (actual < requirement.getHoseWorkerQty()) {
                throw BizException.of(ErrorCode.BIZ_422_X07_HOSE_SHORT, "hoseWorkers",
                        DispatchConstraint.X07.label() + "：需求 " + requirement.getHoseWorkerQty()
                                + " 人，實派 " + actual + " 人");
            }
        }
        if (!taskRepository.confirm(id, ctx.userId())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "任務已被其他請求處理");
        }
        orderRepository.addTransition(order.getId(), OrderStatus.DISPATCHED, OrderStatus.DISPATCHED,
                transitionCodeOf(task.getDeptCode()), ctx.userId(), task.getDeptCode(), null, "{}",
                RequestContext.currentRequestId());

        // 会签完成判定必须跨部门统计本轮全部任务（不能按 owner_dept_id 收窄）
        if (taskRepository.countPendingAll(order.getId(), roundNo) == 0
                && taskRepository.countAll(order.getId(), roundNo) > 0) {
            for (AssignmentRow a : dispatchRepository.systemByOrder(order.getId())) {
                if ("DISPATCHED".equals(a.getStatus())) {
                    dispatchRepository.updateStatus(a.getId(), "DISPATCHED", "DEPT_CONFIRMED", ctx.userId());
                }
            }
            orderRepository.updateStatus(order.getId(), OrderStatus.DISPATCHED, OrderStatus.READY,
                    salesDeptId(ctx), ctx.userId(), order.getVersion());
            orderRepository.addTransition(order.getId(), OrderStatus.DISPATCHED, OrderStatus.READY,
                    OrderAction.DEPT_CONFIRM_ALL.transitionCode(), ctx.userId(), ctx.deptCode(),
                    "四部門會簽完成", "{}", RequestContext.currentRequestId());
        }
        return get(id);
    }

    @Transactional
    public OrderDtos.TaskView reject(UUID id, String reason) {
        ScopeContext ctx = ScopeContextHolder.require();
        DepartmentTaskRow task = taskRepository.get(id);
        assertOwnDept(task, ctx);
        if (!ctx.isDeptHead()) {
            throw new BizException(ErrorCode.SEC_NO_PERMISSION, "部門駁回需部門負責人");
        }
        if (reason == null || reason.isBlank()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "reason", "駁回必須填寫原因與建議調整項");
        }
        RentalOrderRow order = orderRepository.get(task.getOrderId());
        if (!OrderStatus.DISPATCHED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "僅 DISPATCHED 可駁回");
        }
        int roundNo = roundOf(task);
        if (!taskRepository.reject(id, reason, ctx.userId())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "任務已被其他請求處理");
        }
        // T17：本輪全部任務作廢（含已確認的，AC-11「其他部门确认记录作废」）
        taskRepository.voidAllByOrderRound(order.getId(), roundNo, ctx.userId());
        for (AssignmentRow a : dispatchRepository.systemByOrder(order.getId())) {
            if ("DISPATCHED".equals(a.getStatus())) {
                dispatchRepository.updateStatus(a.getId(), "DISPATCHED", "PENDING_REVIEW", ctx.userId());
            }
        }
        orderRepository.updateStatus(order.getId(), OrderStatus.DISPATCHED, OrderStatus.ASSIGNED,
                opsDeptId(ctx), ctx.userId(), order.getVersion());
        orderRepository.addTransition(order.getId(), OrderStatus.DISPATCHED, OrderStatus.ASSIGNED,
                OrderAction.DEPT_REJECT.transitionCode(), ctx.userId(), ctx.deptCode(), reason, "{}",
                RequestContext.currentRequestId());
        // 關閉本輪（下一輪由 T17a 重提開啟）
        approvalRepository.rejectRound(order.getId(), roundNo, reason, ctx.userId());
        return get(id);
    }

    private int currentRoundNo(UUID orderId) {
        ApprovalInstanceRow latest = approvalRepository.latest(orderId);
        return latest == null ? 1 : latest.getRoundNo();
    }

    private int roundOf(DepartmentTaskRow task) {
        return task.getRoundNo() == null ? 1 : task.getRoundNo();
    }

    /** 部門確認的遷移編號：T12 拖車 / T13 大樓 / T14 散喉 / T15 倉庫。 */
    private String transitionCodeOf(String deptCode) {
        switch (deptCode) {
            case "TOW":
                return "T12";
            case "BLD":
                return "T13";
            case "HOSE":
                return "T14";
            case "WH":
                return "T15";
            default:
                return OrderAction.DEPT_CONFIRM.transitionCode();
        }
    }

    private UUID opsDeptId(ScopeContext ctx) {
        DepartmentRow ops = departmentRepository.findByCode("OPS");
        return ops == null ? ctx.deptId() : ops.getId();
    }

    /** NB-01：會簽完成後訂單回到銷售部（報價/對賬責任人）。 */
    private UUID salesDeptId(ScopeContext ctx) {
        DepartmentRow sales = departmentRepository.findByCode("SALES");
        return sales == null ? ctx.deptId() : sales.getId();
    }

    private void assertOwnDept(DepartmentTaskRow task, ScopeContext ctx) {
        if (ctx.isAdmin()) {
            return;
        }
        if (ctx.deptId() == null || !ctx.deptId().equals(task.getOwnerDeptId())) {
            throw new BizException(ErrorCode.BIZ_422_NOT_DEPT_OF_TASK);
        }
    }

    private OrderDtos.TaskView toView(DepartmentTaskRow row) {
        OrderDtos.TaskView v = new OrderDtos.TaskView();
        v.setId(row.getId());
        v.setOrderId(row.getOrderId());
        v.setOrderNo(row.getOrderNo());
        v.setAssignmentId(row.getAssignmentId());
        v.setDeptCode(row.getDeptCode());
        v.setTaskType(row.getTaskType());
        v.setStatus(row.getStatus());
        v.setPlannedAt(row.getPlannedAt());
        v.setPayload(row.getPayload());
        v.setConfirmedAt(row.getConfirmedAt());
        v.setRejectReason(row.getRejectReason());
        v.setVersion(row.getVersion());
        return v;
    }
}
