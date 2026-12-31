package hk.evr.app.service;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.infra.db.entity.ApprovalTaskRow;
import hk.evr.infra.repository.ApprovalTaskRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 动作归属守卫（§5.4 / B-03）：所有 :id 动作路由的归属校验只在这里写一次，
 * 服务层复用同一口径（NI-02：Guard 放行而 Service 用 ctx.userId 二次校验是事故根因）。
 *
 * <ul>
 *   <li>审批任务：{@code assignee_id = 本人 且 status = PENDING}；</li>
 *   <li>代审：仅 {@code level=ADMIN}，且 {@code proxyReason} 必填（DEPT_HEAD 不得代审其他部门）；</li>
 *   <li>审计 {@code actor_id} 恒为真实操作者，{@code assignee_id} 保留归属人。</li>
 * </ul>
 */
@Component
public class ActionGuard {

    private final ApprovalTaskRepository tasks;

    public ActionGuard(ApprovalTaskRepository tasks) {
        this.tasks = tasks;
    }

    /** 审批任务归属判定结果：{@code proxy=true} 表示 ADMIN 代审（必须在决定时写 is_proxy/proxy_reason）。 */
    public static final class TaskClaim {
        private final ApprovalTaskRow task;
        private final boolean proxy;

        TaskClaim(ApprovalTaskRow task, boolean proxy) {
            this.task = task;
            this.proxy = proxy;
        }

        public ApprovalTaskRow task() {
            return task;
        }

        public boolean proxy() {
            return proxy;
        }
    }

    public TaskClaim claimApprovalTask(UUID taskId, String proxyReason) {
        ScopeContext ctx = ScopeContextHolder.require();
        ApprovalTaskRow task = tasks.findRaw(taskId);
        if (task == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!"PENDING".equals(task.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_TASK_ALREADY_DECIDED, "status",
                    "該審批任務已處理（" + task.getStatus() + "），請刷新");
        }
        if (ctx.userId().equals(task.getAssigneeId())) {
            return new TaskClaim(task, false);
        }
        if (ctx.isAdmin()) {
            if (proxyReason == null || proxyReason.isBlank()) {
                throw BizException.of(ErrorCode.BIZ_422_PROXY_REASON_REQUIRED, "proxyReason",
                        "管理者代審必須填寫代審原因");
            }
            return new TaskClaim(task, true);
        }
        throw new BizException(ErrorCode.SEC_TASK_NOT_ASSIGNED);
    }

    public void requireDeptHead(String message) {
        ScopeContext ctx = ScopeContextHolder.require();
        if (!ctx.isDeptHead()) {
            throw new BizException(ErrorCode.SEC_NO_PERMISSION, message);
        }
    }

    /** 部門任務/派工歸屬：管理者全量，其餘必須是本部門。 */
    public void requireOwnDept(UUID ownerDeptId) {
        ScopeContext ctx = ScopeContextHolder.require();
        if (ctx.isAdmin()) {
            return;
        }
        if (ctx.deptId() == null || !ctx.deptId().equals(ownerDeptId)) {
            throw new BizException(ErrorCode.BIZ_422_NOT_DEPT_OF_TASK);
        }
    }
}
