package hk.evr.common.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** JWT 配置（方案 §9.4：短时效 access + refresh 轮换）。 */
@ConfigurationProperties(prefix = "evr.jwt")
public class JwtProperties {

    /** 签名密钥（HS256，至少 32 字节）。生产由环境变量 JWT_SECRET 注入。 */
    private String secret = "dev-only-secret-change-me-0123456789abcdef";
    private String issuer = "evr";
    private long accessTtlSeconds = 1800;
    private long refreshTtlSeconds = 604800;

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public long getAccessTtlSeconds() {
        return accessTtlSeconds;
    }

    public void setAccessTtlSeconds(long accessTtlSeconds) {
        this.accessTtlSeconds = accessTtlSeconds;
    }

    public long getRefreshTtlSeconds() {
        return refreshTtlSeconds;
    }

    public void setRefreshTtlSeconds(long refreshTtlSeconds) {
        this.refreshTtlSeconds = refreshTtlSeconds;
    }
}
