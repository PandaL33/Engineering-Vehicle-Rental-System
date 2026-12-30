package hk.evr.common.scope;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.UserLevel;

import java.util.Set;
import java.util.UUID;

/** 当前请求的 {@link ScopeContext} 持有者（由 JWT 过滤器写入，请求结束清理）。 */
public final class ScopeContextHolder {

    private static final ThreadLocal<ScopeContext> CURRENT = new ThreadLocal<>();

    private ScopeContextHolder() {
    }

    public static void set(ScopeContext context) {
        CURRENT.set(context);
    }

    public static ScopeContext get() {
        return CURRENT.get();
    }

    public static ScopeContext require() {
        ScopeContext ctx = CURRENT.get();
        if (ctx == null) {
            throw new BizException(ErrorCode.SEC_UNAUTHENTICATED);
        }
        return ctx;
    }

    public static void clear() {
        CURRENT.remove();
    }

    /**
     * 测试/工具：构造一个可用的假上下文（无权限码时按 ALL 处理会破坏 fail-closed，
     * 因此这里必须显式传 permission）。
     */
    public static ScopeContext fake(UUID userId, UUID deptId, String deptCode, UserLevel level,
                                    String permCode, ScopeType scope) {
        return ScopeContext.builder(userId, deptId, deptCode, level)
                .userName("tester")
                .roles(Set.of())
                .permission(permCode, scope)
                .build();
    }
}
