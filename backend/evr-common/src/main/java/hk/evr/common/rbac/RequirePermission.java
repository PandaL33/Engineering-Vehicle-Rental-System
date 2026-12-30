package hk.evr.common.rbac;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口功能权限（方案 §5.3 ①）。
 *
 * <p>fail-closed：{@code /api/**} 下未声明本注解且不在白名单的接口，运行时直接 403，
 * 启动自检也会拒绝（见 {@code ApiGuardVerifier}）。
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface RequirePermission {

    /** 权限码，如 {@link PermCode#ORG_MANAGE}。 */
    String value();
}
