package hk.evr.common.rbac;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.List;

/**
 * 接口层权限强制点（方案 §5.3 ① Guard 链）。
 *
 * <p>fail-closed 三态：
 * <ul>
 *   <li>声明了 {@link RequirePermission} 但上下文无该码 → 403 {@code SEC_NO_PERMISSION}，并写 DENIED 审计；</li>
 *   <li>未声明且不在白名单 → 403 {@code SEC_ROUTE_NOT_GUARDED}（启动自检亦会拒绝）；</li>
 *   <li>未认证 → 401（由 JWT 过滤器保证，这里兜底）。</li>
 * </ul>
 */
public class PermissionInterceptor implements HandlerInterceptor {

    private final AuditWriter auditWriter;
    private final List<String> publicPrefixes;

    public PermissionInterceptor(AuditWriter auditWriter, List<String> publicPrefixes) {
        this.auditWriter = auditWriter;
        this.publicPrefixes = List.copyOf(publicPrefixes);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        String path = request.getRequestURI();
        if (isPublic(path)) {
            return true;
        }
        HandlerMethod handlerMethod = (HandlerMethod) handler;
        RequirePermission annotation = handlerMethod.getMethodAnnotation(RequirePermission.class);
        if (annotation == null) {
            annotation = handlerMethod.getBeanType().getAnnotation(RequirePermission.class);
        }
        ScopeContext ctx = ScopeContextHolder.require();
        if (annotation == null) {
            auditWriter.denied("route.guard", "route", path);
            throw new BizException(ErrorCode.SEC_ROUTE_NOT_GUARDED, "介面未宣告權限：" + path);
        }
        if (!ctx.hasPermission(annotation.value())) {
            auditWriter.denied(annotation.value(), "route", path);
            throw new BizException(ErrorCode.SEC_NO_PERMISSION,
                    "缺少功能權限：" + annotation.value());
        }
        return true;
    }

    private boolean isPublic(String path) {
        for (String prefix : publicPrefixes) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public List<String> publicPrefixes() {
        return publicPrefixes;
    }
}
