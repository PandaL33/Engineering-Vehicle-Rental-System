package hk.evr.common.auth;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/** 签发/校验 JWT（HS256）。 */
public class JwtService {

    public static final String CLAIM_TYPE = "typ";
    public static final String CLAIM_DEPT = "dept";
    public static final String CLAIM_LEVEL = "lvl";
    public static final String CLAIM_NAME = "name";
    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private final JwtProperties properties;
    private final SecretKey key;

    public JwtService(JwtProperties properties) {
        this.properties = properties;
        byte[] raw = properties.getSecret().getBytes(StandardCharsets.UTF_8);
        if (raw.length < 32) {
            throw new IllegalStateException("evr.jwt.secret 至少需要 32 字节（当前 " + raw.length + "）");
        }
        this.key = Keys.hmacShaKeyFor(raw);
    }

    public String issueAccess(String userId, String deptId, String level, String name) {
        Instant now = Instant.now();
        return Jwts.builder()
                .setIssuer(properties.getIssuer())
                .setSubject(userId)
                .setId(UUID.randomUUID().toString())
                .setIssuedAt(Date.from(now))
                .setExpiration(Date.from(now.plusSeconds(properties.getAccessTtlSeconds())))
                .claim(CLAIM_TYPE, TYPE_ACCESS)
                .claim(CLAIM_DEPT, deptId)
                .claim(CLAIM_LEVEL, level)
                .claim(CLAIM_NAME, name)
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    public String issueRefresh(String userId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .setIssuer(properties.getIssuer())
                .setSubject(userId)
                .setId(UUID.randomUUID().toString())
                .setIssuedAt(Date.from(now))
                .setExpiration(Date.from(now.plusSeconds(properties.getRefreshTtlSeconds())))
                .claim(CLAIM_TYPE, TYPE_REFRESH)
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /** 校验并解析；类型不符按无效处理（refresh 不能当 access 用）。 */
    public Claims parse(String token, String expectedType) {
        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(key)
                    .requireIssuer(properties.getIssuer())
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            if (!expectedType.equals(claims.get(CLAIM_TYPE, String.class))) {
                throw new BizException(ErrorCode.SEC_TOKEN_INVALID);
            }
            return claims;
        } catch (ExpiredJwtException e) {
            throw new BizException(ErrorCode.SEC_TOKEN_EXPIRED);
        } catch (JwtException | IllegalArgumentException e) {
            throw new BizException(ErrorCode.SEC_TOKEN_INVALID);
        }
    }

    public long accessTtlSeconds() {
        return properties.getAccessTtlSeconds();
    }

    public long refreshTtlSeconds() {
        return properties.getRefreshTtlSeconds();
    }
}
