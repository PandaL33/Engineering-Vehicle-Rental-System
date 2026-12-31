package hk.evr.app.service;

import hk.evr.app.api.dto.OrderDtos;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.domain.order.OrderStatus;
import hk.evr.infra.db.entity.ApprovalInstanceRow;
import hk.evr.infra.db.entity.ApprovalTaskRow;
import hk.evr.infra.db.entity.DepartmentTaskRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.domain.workflow.ApprovalDecision;
import hk.evr.domain.workflow.ApprovalNode;
import hk.evr.infra.repository.ApprovalInstanceRepository;
import hk.evr.infra.repository.ApprovalTaskRepository;
import hk.evr.infra.repository.DepartmentTaskRepository;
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
    private final ApprovalInstanceRepository approvalInstances;
    private final ApprovalTaskRepository approvalTasks;
    private final ApprovalService approvalService;
    private final ActionGuard actionGuard;

    public DepartmentTaskService(DepartmentTaskRepository taskRepository, OrderRepository orderRepository,
                                 ApprovalInstanceRepository approvalInstances, ApprovalTaskRepository approvalTasks,
                                 ApprovalService approvalService, ActionGuard actionGuard) {
        this.taskRepository = taskRepository;
        this.orderRepository = orderRepository;
        this.approvalInstances = approvalInstances;
        this.approvalTasks = approvalTasks;
        this.approvalService = approvalService;
        this.actionGuard = actionGuard;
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
        actionGuard.requireOwnDept(task.getOwnerDeptId());
        if (!"PENDING".equals(task.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "任務已處理，不可再修改");
        }
        taskRepository.updatePayload(id, req.getPlannedAt(), req.getPayload() == null ? task.getPayload()
                : req.getPayload(), ctx.userId(), req.getVersion() == null ? task.getVersion() : req.getVersion());
        return get(id);
    }

    @Transactional
    public OrderDtos.TaskView confirm(UUID id) {
        DepartmentTaskRow task = taskRepository.get(id);
        actionGuard.requireOwnDept(task.getOwnerDeptId());
        actionGuard.requireDeptHead("部門確認需部門負責人");
        if (!"PENDING".equals(task.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "任務已處理，不可再修改");
        }
        // B-1：X-06/X-07 与执行记录同步收在 ApprovalService.decide 内，与待办中心同一路径
        approvalService.decide(resolveApprovalTask(task).getId(), ApprovalDecision.APPROVED, null, null);
        return get(id);
    }

    @Transactional
    public OrderDtos.TaskView reject(UUID id, String reason) {
        ScopeContext ctx = ScopeContextHolder.require();
        DepartmentTaskRow task = taskRepository.get(id);
        actionGuard.requireOwnDept(task.getOwnerDeptId());
        actionGuard.requireDeptHead("部門駁回需部門負責人");
        if (reason == null || reason.isBlank()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "reason", "駁回必須填寫原因與建議調整項");
        }
        RentalOrderRow order = orderRepository.get(task.getOrderId());
        if (!OrderStatus.DISPATCHED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "僅 DISPATCHED 可駁回");
        }
        ApprovalTaskRow approvalTask = resolveApprovalTask(task);
        // 执行记录先落 REJECTED 留证；审批事实由 ApprovalService 作废其余未决任务并回退订单
        if (!taskRepository.reject(id, reason, ctx.userId())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status", "任務已被其他請求處理");
        }
        approvalService.decide(approvalTask.getId(), ApprovalDecision.REJECTED, reason, null);
        return get(id);
    }

    /**
     * 部門執行記錄 → 對應的 approval_task（優先取建任務時寫入的外鍵）。
     * B-1 整改：错报「當前沒有在途的部門會簽」会掩盖真实状态（任务已通过/已作废），
     * 这里按租约状态分别给出可操作文案。
     */
    private ApprovalTaskRow resolveApprovalTask(DepartmentTaskRow task) {
        if (task.getApprovalTaskId() != null) {
            ApprovalTaskRow linked = approvalTasks.findRaw(task.getApprovalTaskId());
            if (linked == null) {
                throw BizException.of(ErrorCode.BIZ_409_INSTANCE_CLOSED, "approval",
                        "本部門任務關聯的審批任務已不存在，請刷新訂單後重試");
            }
            if (!"PENDING".equals(linked.getStatus())) {
                throw BizException.of(ErrorCode.BIZ_409_TASK_ALREADY_DECIDED, "status",
                        "該部門審批任務已" + statusLabel(linked.getStatus()) + "，請刷新後查看最新狀態");
            }
            return linked;
        }
        ApprovalInstanceRow instance = approvalInstances.findInFlight(ApprovalEngine.OBJECT_ORDER,
                task.getOrderId(), ApprovalEngine.FLOW_ORDER_DISPATCH, ApprovalNode.AP_3_6.code());
        if (instance == null) {
            throw BizException.of(ErrorCode.BIZ_409_INSTANCE_CLOSED, "approval",
                    "當前沒有在途的部門會簽（可能已結束或尚未開啟），請刷新後重試");
        }
        ApprovalTaskRow fallback = approvalTasks.findByInstanceAndDept(instance.getId(), task.getDeptCode());
        if (fallback == null) {
            throw BizException.of(ErrorCode.BIZ_409_INSTANCE_CLOSED, "approval",
                    "本部門在當前會簽中沒有待辦審批任務，請刷新後重試");
        }
        if (!"PENDING".equals(fallback.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_TASK_ALREADY_DECIDED, "status",
                    "該部門審批任務已" + statusLabel(fallback.getStatus()) + "，請刷新後查看最新狀態");
        }
        return fallback;
    }

    private String statusLabel(String status) {
        switch (status) {
            case "APPROVED":
                return "通過";
            case "REJECTED":
                return "駁回";
            case "VOIDED":
                return "作廢";
            case "EXPIRED":
                return "超時失效";
            default:
                return "處理";
        }
    }

    private int currentRoundNo(UUID orderId) {
        ApprovalInstanceRow latest = approvalInstances.latestByOrder(orderId);
        return latest == null ? 1 : latest.getRoundNo();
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
