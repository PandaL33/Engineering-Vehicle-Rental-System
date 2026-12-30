package hk.evr.app.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/** 安全相关配置：公开路径（无需登录）清单。 */
@ConfigurationProperties(prefix = "evr.security")
public class SecurityProperties {

    /**
     * 免认证前缀。缺省只放登入/续期/探针/接口文档；其余 /api/** 一律要求 access token。
     */
    private List<String> publicPaths = new ArrayList<>(List.of(
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/healthz",
            "/readyz",
            "/actuator",
            "/v3/api-docs",
            "/swagger-ui",
            "/error"
    ));

    public List<String> getPublicPaths() {
        return publicPaths;
    }

    public void setPublicPaths(List<String> publicPaths) {
        this.publicPaths = publicPaths;
    }
}
