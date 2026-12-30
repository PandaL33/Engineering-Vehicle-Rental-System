package hk.evr.app.api.auth;

import hk.evr.app.api.dto.AuthDtos;
import hk.evr.app.service.AuthService;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;

/** 认证与当前用户（方案 §4.1）。 */
@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/auth/login")
    public Result<AuthDtos.AuthResponse> login(@Valid @RequestBody AuthDtos.LoginRequest request) {
        return Result.ok(authService.login(request), RequestContext.currentRequestId());
    }

    @PostMapping("/auth/refresh")
    public Result<AuthDtos.AuthResponse> refresh(@Valid @RequestBody AuthDtos.RefreshRequest request) {
        return Result.ok(authService.refresh(request), RequestContext.currentRequestId());
    }

    /**
     * 注销：当前实现为无状态（客户端丢弃 token）。
     * 旧 refresh 的即时吊销需要 Redis 黑名单，随 M2 的 redis 依赖一起落地（见 README 已知限制）。
     */
    @PostMapping("/auth/logout")
    @RequirePermission(PermCode.ORG_READ)
    @DataScope(resource = Resource.USER, perm = PermCode.ORG_READ)
    public ResponseEntity<Void> logout() {
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @RequirePermission(PermCode.ORG_READ)
    @DataScope(resource = Resource.USER, perm = PermCode.ORG_READ)
    public Result<AuthDtos.MeView> me() {
        return Result.ok(authService.me(), RequestContext.currentRequestId());
    }
}
