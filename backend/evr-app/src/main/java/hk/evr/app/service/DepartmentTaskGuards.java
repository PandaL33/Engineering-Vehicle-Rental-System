package hk.evr.app.service;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.domain.dispatch.DispatchConstraint;
import hk.evr.domain.order.OrderAction;
import hk.evr.domain.order.OrderStatus;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.DepartmentTaskRow;
import hk.evr.infra.db.entity.OrderRequirementRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.repository.DepartmentTaskRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.OrderRepository;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 四部门确认前的业务校验（X-06 拖車時間 / X-07 駁喉人數）。
 *
 * <p>B-1 整改：这些校验原先只写在 {@code DepartmentTaskService.confirm}，
 * 审批中心 {@code /approvals/tasks/:id/approve} 绕过它们即可让 0 名駁喉工的散喉会签通过。
 * 现在收敛到本组件，由 {@code ApprovalService.decide} 的 APPROVED 分支在 {@code decideIfPending}
 * 之前调用；{@code DepartmentTaskService.confirm} 也走同一条路径，保证两个入口同一口径。
 */
@Component
public class DepartmentTaskGuards {

    private final DepartmentTaskRepository tasks;
    private final OrderRepository orders;
    private final DispatchRepository dispatch;

    public DepartmentTaskGuards(DepartmentTaskRepository tasks, OrderRepository orders,
                                DispatchRepository dispatch) {
        this.tasks = tasks;
        this.orders = orders;
        this.dispatch = dispatch;
    }

    /**
     * 本部门通过前的校验，返回本轮本部门的执行记录（供调用方同步状态）。
     * 无执行记录（非四部门会签对象）时返回空列表，不做业务校验。
     */
    public List<DepartmentTaskRow> checkBeforeApprove(UUID orderId, int roundNo, String deptCode) {
        RentalOrderRow order = orders.findRaw(orderId);
        if (order == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!OrderStatus.DISPATCHED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "訂單狀態 " + order.getStatus() + " 不可部門確認");
        }
        List<DepartmentTaskRow> rows = tasks.listRawByOrderRoundDept(orderId, roundNo, deptCode);
        for (DepartmentTaskRow row : rows) {
            if ("TOWING".equals(row.getTaskType()) && row.getPlannedAt() != null) {
                // X-06：与整张订单最早作业开始比较（不含已取消需求行）
                OffsetDateTime windowStart = orders.earliestWindowStart(order.getId());
                if (windowStart != null && row.getPlannedAt().isAfter(windowStart)) {
                    throw BizException.of(ErrorCode.BIZ_422_X06_TOW_TIME_CONFLICT, "plannedAt",
                            "拖車時間 " + row.getPlannedAt() + " 晚於作業開始 " + windowStart);
                }
            }
            if ("HOSE".equals(row.getTaskType()) && row.getAssignmentId() != null) {
                AssignmentRow assignment = dispatch.findRaw(row.getAssignmentId());
                if (assignment == null) {
                    continue;
                }
                OrderRequirementRow requirement = orders.requirementRaw(assignment.getRequirementId());
                int actual = dispatch.countHoseWorkers(assignment.getId());
                if (actual < requirement.getHoseWorkerQty()) {
                    throw BizException.of(ErrorCode.BIZ_422_X07_HOSE_SHORT, "hoseWorkers",
                            DispatchConstraint.X07.label() + "：需求 " + requirement.getHoseWorkerQty()
                                    + " 人，實派 " + actual + " 人");
                }
            }
        }
        return rows;
    }

    /** 部門確認的遷移編號：T12 拖車 / T13 大樓 / T14 散喉 / T15 倉庫。 */
    public String transitionCodeOf(String deptCode) {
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
}
