package hk.evr.app.config;

import hk.evr.common.scope.DataScopeInterceptor;
import hk.evr.common.scope.ScopeFragmentFactory;
import hk.evr.common.scope.ScopeRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 数据范围链装配。
 *
 * <p>注意装配顺序：{@link DataScopeInterceptor} 必须在 SqlSessionFactory 创建前就是 Bean
 * （MyBatis 自动配置会把容器里的 Interceptor 挂进 Configuration）；而 {@link ScopeRegistry}
 * 的内容由 {@code StartupGuard} 在工厂建好后填充——两者解耦，避免循环依赖。
 */
@Configuration
public class ScopeConfig {

    @Bean
    public ScopeRegistry scopeRegistry() {
        return new ScopeRegistry();
    }

    @Bean
    public ScopeFragmentFactory scopeFragmentFactory() {
        return new ScopeFragmentFactory();
    }

    @Bean
    public DataScopeInterceptor dataScopeInterceptor(ScopeRegistry scopeRegistry,
                                                     ScopeFragmentFactory scopeFragmentFactory) {
        return new DataScopeInterceptor(scopeRegistry, scopeFragmentFactory);
    }
}
