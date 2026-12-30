package hk.evr.common.scope;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明「该语句受数据范围约束」（方案 §5.3 ①）。
 *
 * <p>可标在 Mapper 接口（对该命名空间全部语句生效）或单个方法（覆盖接口级声明）。
 * 未标注且未标 {@link NoDataScope} 的 SELECT/UPDATE/DELETE 语句在启动自检时直接失败，
 * 杜绝"新写的 SQL 忘了过 scope"。
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface DataScope {

    /** 资源类型：决定片段引用的表名与列名。 */
    Resource resource();

    /** 功能权限码，用于取该用户在此权限下的数据范围（fail-closed：无该码即 403）。 */
    String perm();

    /**
     * SQL 中该表的别名；留空表示用表名限定（SQL 未起别名时必须留空）。
     */
    String alias() default "";

    /**
     * 语句内已手工包含 scope 片段（XML {@code <include refid="scopeFragment"/>}），拦截器不再重复注入。
     */
    boolean alreadyScoped() default false;
}
