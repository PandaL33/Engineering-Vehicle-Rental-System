package hk.evr.app.api;

import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 防退化测试（方案 §5.3 "缺失 @RequirePermission 或 @DataScope 即失败"）：
 * 不启动容器，直接扫描 Controller 注解；启动期另有 {@code ApiGuardVerifier} 兜底。
 */
class ApiGuardAnnotationTest {

    private static final List<String> PUBLIC_PATHS = List.of("/api/v1/auth/login", "/api/v1/auth/refresh");

    @Test
    void everyApiRouteDeclaresPermissionAndDataScope() {
        List<String> violations = new ArrayList<>();
        for (Class<?> controller : controllers()) {
            RequestMapping base = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
            String basePath = base == null || base.path().length == 0 ? "" : base.path()[0];
            for (Method method : controller.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null || mapping.path().length == 0) {
                    continue;
                }
                String path = basePath + mapping.path()[0];
                if (!path.startsWith("/api/") || PUBLIC_PATHS.contains(path)) {
                    continue;
                }
                if (AnnotatedElementUtils.findMergedAnnotation(method, RequirePermission.class) == null) {
                    violations.add(controller.getSimpleName() + "#" + method.getName() + " 缺少 @RequirePermission");
                }
                if (AnnotatedElementUtils.findMergedAnnotation(method, DataScope.class) == null) {
                    violations.add(controller.getSimpleName() + "#" + method.getName() + " 缺少 @DataScope");
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    void scannerFindsControllers() {
        assertThat(controllers()).isNotEmpty();
    }

    private Set<Class<?>> controllers() {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<BeanDefinition> candidates = scanner.findCandidateComponents("hk.evr.app.api");
        Set<Class<?>> classes = new java.util.HashSet<>();
        for (BeanDefinition definition : candidates) {
            try {
                classes.add(Class.forName(definition.getBeanClassName()));
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
        }
        return classes;
    }
}
