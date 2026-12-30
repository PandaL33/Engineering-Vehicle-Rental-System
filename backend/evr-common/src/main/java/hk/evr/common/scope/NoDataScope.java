package hk.evr.common.scope;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 显式豁免数据范围（必须写清原因），例如登入前按手机号查账号、审计追加写入。
 *
 * <p>豁免清单在启动自检与单测中可见，避免"静默放行"。
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface NoDataScope {

    /** 豁免原因（会出现在启动日志与自检报错里）。 */
    String value();
}
