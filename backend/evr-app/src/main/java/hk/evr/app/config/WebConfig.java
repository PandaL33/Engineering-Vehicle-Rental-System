package hk.evr.app.config;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.rbac.PermissionInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** MVC 装配：权限拦截器 + 开发期跨域（Vite dev server）。 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AuditWriter auditWriter;
    private final SecurityProperties securityProperties;

    public WebConfig(AuditWriter auditWriter, SecurityProperties securityProperties) {
        this.auditWriter = auditWriter;
        this.securityProperties = securityProperties;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PermissionInterceptor(auditWriter, securityProperties.getPublicPaths()))
                .addPathPatterns("/api/**");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns("http://localhost:*", "http://127.0.0.1:*")
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("X-Request-Id")
                .maxAge(3600);
    }
}
