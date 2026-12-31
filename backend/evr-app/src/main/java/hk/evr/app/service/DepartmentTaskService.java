package hk.evr.app.service;

import hk.evr.app.api.dto.OrderDtos;
import hk.evr.common.api.RequestContext;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.domain.dispatch.DispatchConstraint;
import hk.evr.domain.order.OrderStatus;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.DepartmentTaskRow;
import hk.evr.infra.db.entity.OrderRequirementRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.repository.DepartmentTaskRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** 四部门会签（§4.5 / T12–T17）：安排 → 负责人确认；任一部门驳回即整体退回派工。 */
@Service
public class DepartmentTaskService {

    private final DepartmentTaskRepository taskRepository;
    private final OrderRepository orderRepository;
    private final DispatchRepository dispatchRepository;

    public DepartmentTaskService(DepartmentTaskRepository taskRepository, OrderRepository orderRepository,
                                 DispatchRepository dispatchRepository) {
        this.taskRepository = taskRepository;
        this.orderRepository = orderRepository;
        this.dispatchRepository = dispatchRepository;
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

    public List<OrderDtos.TaskView> byOrder(UUID orderId) {
        orderRepository.get(orderId);
        return taskRepository.byOrder(orderId).stream().map(this::toView).collect(Collectors.toList());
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
        if (!OrderStatus.DISPATCHED.equals(order.getStatus()) && !OrderStatus.READY.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "訂單狀態 " + order.getStatus() + " 不可部門確認");
        }
        if ("TOWING".equals(task.getTaskType()) && task.getPlannedAt() != null) {
            java.time.OffsetDateTime windowStart = orderRepository.requirements(order.getId()).stream()
                    .map(OrderRequirementRow::getWindowStartAt).min(java.time.OffsetDateTime::compareTo).orElse(null);
            if (windowStart != null && task.getPlannedAt().isAfter(windowStart)) {
                throw BizException.of(ErrorCode.BIZ_422_X06_TOW_TIME_CONFLICT, "plannedAt",
                        "拖車時間 " + task.getPlannedAt() + " 晚於作業開始 " + windowStart);
            }
        }
        if ("HOSE".equals(task.getTaskType()) && task.getAssignmentId() != null) {
            AssignmentRow assignment = dispatchRepository.get(task.getAssignmentId());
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
        if (taskRepository.countPending(order.getId()) == 0) {
            for (AssignmentRow a : dispatchRepository.byOrder(order.getId())) {
                if ("DISPATCHED".equals(a.getStatus())) {
                    dispatchRepository.updateStatus(a.getId(), "DISPATCHED", "DEPT_CONFIRMED", ctx.userId());
                }
            }
            orderRepository.updateStatus(order.getId(), OrderStatus.DISPATCHED, OrderStatus.READY,
                    order.getOwnerDeptId(), ctx.userId(), order.getVersion());
            orderRepository.addTransition(order.getId(), OrderStatus.DISPATCHED, OrderStatus.READY,
                    "DEPT_CONFIRM_ALL", ctx.userId(), ctx.deptCode(), "四部門會簽完成",
                    "{}", RequestContext.currentRequestId());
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
        RentalOrderRow order = orderRepository.get(task.getOrderId());
        if (!OrderStatus.DISPATCHED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "僅 DISPATCHED 可駁回");
        }
        if (!taskRepository.reject(id, reason, ctx.userId())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "任務已被其他請求處理");
        }
        taskRepository.voidPendingByOrder(order.getId(), ctx.userId());
        for (AssignmentRow a : dispatchRepository.byOrder(order.getId())) {
            if ("DISPATCHED".equals(a.getStatus())) {
                dispatchRepository.updateStatus(a.getId(), "DISPATCHED", "PENDING_REVIEW", ctx.userId());
            }
        }
        orderRepository.updateStatus(order.getId(), OrderStatus.DISPATCHED, OrderStatus.ASSIGNED,
                order.getOwnerDeptId(), ctx.userId(), order.getVersion());
        orderRepository.addTransition(order.getId(), OrderStatus.DISPATCHED, OrderStatus.ASSIGNED, "DEPT_REJECT",
                ctx.userId(), ctx.deptCode(), reason, "{}", RequestContext.currentRequestId());
        return get(id);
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
