package hk.evr.app.config;

import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 接口守卫防退化：启动时遍历全部 /api 路由，缺 {@code @RequirePermission} 或 {@code @DataScope}
 * 且不在公开白名单者，直接拒绝启动（方案 §5.3 "未声明者默认拒绝（fail-closed）"）。
 */
@Component
public class ApiGuardVerifier implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ApiGuardVerifier.class);

    private final RequestMappingHandlerMapping handlerMapping;
    private final SecurityProperties securityProperties;

    public ApiGuardVerifier(@Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping,
                            SecurityProperties securityProperties) {
        this.handlerMapping = handlerMapping;
        this.securityProperties = securityProperties;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
            Set<String> patterns = entry.getKey().getPatternValues();
            for (String pattern : patterns) {
                if (!pattern.startsWith("/api/") || isPublic(pattern)) {
                    continue;
                }
                checked++;
                HandlerMethod handler = entry.getValue();
                if (resolvePermission(handler) == null) {
                    missing.add(pattern + " 缺少 @RequirePermission");
                }
                if (resolveDataScope(handler) == null) {
                    missing.add(pattern + " 缺少 @DataScope");
                }
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("接口守衛自檢失敗（" + missing.size() + " 項）：\n - "
                    + String.join("\n - ", missing));
        }
        log.info("接口守衛自檢通過：{} 條 /api 路由均聲明了權限與數據範圍", checked);
    }

    private RequirePermission resolvePermission(HandlerMethod handler) {
        RequirePermission annotation = handler.getMethodAnnotation(RequirePermission.class);
        return annotation != null ? annotation : handler.getBeanType().getAnnotation(RequirePermission.class);
    }

    private DataScope resolveDataScope(HandlerMethod handler) {
        DataScope annotation = handler.getMethodAnnotation(DataScope.class);
        return annotation != null ? annotation : handler.getBeanType().getAnnotation(DataScope.class);
    }

    private boolean isPublic(String path) {
        return securityProperties.getPublicPaths().stream().anyMatch(path::startsWith);
    }
}
