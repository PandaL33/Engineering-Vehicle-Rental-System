package hk.evr.app.service;

import hk.evr.common.scope.ScopeContext;

import java.util.UUID;

/**
 * 单据审批处理器（AP-7～AP-10）。
 *
 * <p>把「审批事实」与「单据状态推进」绑定在同一个事务里：
 * 待办中心一键通过、业务页面的审核按钮、管理者代审，三条入口都走同一处理器，
 * 避免出现"审批已通过但单据仍 PENDING"的双向分叉（M3 的 B-1 教训）。
 */
public interface ApprovalObjectHandler {

    /** 审批对象类型（与 ck_approval_object_type 一致）。 */
    String objectType();

    /** 通过前的业务守卫（金额一致、签名齐全等），失败直接 422 且不落审批事实。 */
    default void beforeApprove(UUID objectId, ScopeContext ctx) {
    }

    void onApproved(UUID objectId, int roundNo, ScopeContext ctx);

    void onRejected(UUID objectId, int roundNo, String reason, ScopeContext ctx);
}
