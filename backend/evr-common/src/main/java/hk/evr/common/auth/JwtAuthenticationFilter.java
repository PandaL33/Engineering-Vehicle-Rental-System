package hk.evr.common.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import hk.evr.common.api.RequestContext;
import hk.evr.common.errors.ApiError;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import io.jsonwebtoken.Claims;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;

/**
 * 认证强制点：解析 Bearer token → 构建 {@link ScopeContext} → 写入 ThreadLocal。
 *
 * <p>白名单只放登入/续期/探针/文档；其余 /api/** 一律要求 access token。
 * 失败直接输出错误包络（401），不进入 MVC。
 */
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final JwtService jwtService;
    private final UserContextLoader userContextLoader;
    private final ObjectMapper objectMapper;
    private final List<String> publicPrefixes;

    public JwtAuthenticationFilter(JwtService jwtService, UserContextLoader userContextLoader,
                                   ObjectMapper objectMapper, List<String> publicPrefixes) {
        this.jwtService = jwtService;
        this.userContextLoader = userContextLoader;
        this.objectMapper = objectMapper;
        this.publicPrefixes = List.copyOf(publicPrefixes);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        for (String prefix : publicPrefixes) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return "OPTIONS".equalsIgnoreCase(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith(BEARER)) {
            writeError(response, ErrorCode.SEC_UNAUTHENTICATED);
            return;
        }
        try {
            Claims claims = jwtService.parse(header.substring(BEARER.length()).trim(), JwtService.TYPE_ACCESS);
            ScopeContext ctx = userContextLoader.load(claims.getSubject());
            ScopeContextHolder.set(ctx);
            chain.doFilter(request, response);
        } catch (BizException e) {
            writeError(response, e.errorCode());
        } finally {
            ScopeContextHolder.clear();
        }
    }

    private void writeError(HttpServletResponse response, ErrorCode code) throws IOException {
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        ApiError body = new ApiError(code.code(), code.defaultMessage(), List.of(),
                RequestContext.currentRequestId());
        objectMapper.writeValue(response.getWriter(), body);
    }
}
