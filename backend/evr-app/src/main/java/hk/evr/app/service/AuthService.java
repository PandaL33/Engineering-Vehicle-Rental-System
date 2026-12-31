package hk.evr.app.service;

import hk.evr.app.api.dto.AuthDtos;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.auth.JwtService;
import hk.evr.common.auth.PasswordHasher;
import hk.evr.common.auth.TokenPair;
import hk.evr.common.auth.UserContextLoader;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.scope.ScopeType;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.UserRow;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.UserRepository;
import io.jsonwebtoken.Claims;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 登入 / 续期 / 当前用户。 */
@Service
public class AuthService {

    private static final int MAX_FAILED = 5;
    private static final int LOCK_MINUTES = 15;

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final JwtService jwtService;
    private final PasswordHasher passwordHasher;
    private final UserContextLoader userContextLoader;
    private final AuditWriter auditWriter;

    public AuthService(UserRepository userRepository, DepartmentRepository departmentRepository,
                       JwtService jwtService, PasswordHasher passwordHasher,
                       UserContextLoader userContextLoader, AuditWriter auditWriter) {
        this.userRepository = userRepository;
        this.departmentRepository = departmentRepository;
        this.jwtService = jwtService;
        this.passwordHasher = passwordHasher;
        this.userContextLoader = userContextLoader;
        this.auditWriter = auditWriter;
    }

    /** 账号密码登入；失败计数与 15 分钟锁定见方案 §9.4。 */
    @Transactional
    public AuthDtos.AuthResponse login(AuthDtos.LoginRequest request) {
        UserRow user = userRepository.findByLogin(request.getLogin().trim());
        if (user == null) {
            throw new BizException(ErrorCode.SEC_LOGIN_FAILED);
        }
        if ("DISABLED".equals(user.getStatus())) {
            throw new BizException(ErrorCode.SEC_ACCOUNT_DISABLED);
        }
        OffsetDateTime now = OffsetDateTime.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new BizException(ErrorCode.SEC_ACCOUNT_LOCKED);
        }
        if (!passwordHasher.matches(request.getPassword(), user.getPasswordHash())) {
            int failed = (user.getFailedLoginCount() == null ? 0 : user.getFailedLoginCount()) + 1;
            OffsetDateTime lockedUntil = failed >= MAX_FAILED ? now.plusMinutes(LOCK_MINUTES) : null;
            userRepository.updateLoginState(user.getId(), failed, lockedUntil, user.getLastLoginAt());
            auditWriter.denied("auth.login", "app_user", user.getId().toString());
            if (lockedUntil != null) {
                throw new BizException(ErrorCode.SEC_ACCOUNT_LOCKED,
                        "密碼錯誤次數過多，帳號已鎖定 " + LOCK_MINUTES + " 分鐘");
            }
            throw new BizException(ErrorCode.SEC_LOGIN_FAILED);
        }
        userRepository.updateLoginState(user.getId(), 0, null, now);
        ScopeContext ctx = userContextLoader.load(user.getId().toString());
        return respond(user, ctx);
    }

    /** refresh 轮换：校验类型与有效期后重新签发。（旧 refresh 的即时吊销随 Redis 黑名单在 M2 落地） */
    public AuthDtos.AuthResponse refresh(AuthDtos.RefreshRequest request) {
        Claims claims = jwtService.parse(request.getRefreshToken(), JwtService.TYPE_REFRESH);
        UserRow user = userRepository.findRaw(UUID.fromString(claims.getSubject()));
        if (user == null) {
            throw new BizException(ErrorCode.SEC_TOKEN_INVALID);
        }
        if ("DISABLED".equals(user.getStatus())) {
            throw new BizException(ErrorCode.SEC_ACCOUNT_DISABLED);
        }
        ScopeContext ctx = userContextLoader.load(user.getId().toString());
        return respond(user, ctx);
    }

    /** GET /me：部门 + 权限码 + 数据范围（前端菜单依据）。 */
    public AuthDtos.MeView me() {
        ScopeContext ctx = ScopeContextHolder.require();
        UserRow user = userRepository.get(ctx.userId());
        return meView(user, ctx);
    }

    private AuthDtos.AuthResponse respond(UserRow user, ScopeContext ctx) {
        String access = jwtService.issueAccess(user.getId().toString(), String.valueOf(user.getDeptId()),
                user.getLevel(), user.getName());
        String refresh = jwtService.issueRefresh(user.getId().toString());
        TokenPair pair = new TokenPair(access, refresh, jwtService.accessTtlSeconds(), jwtService.refreshTtlSeconds());

        AuthDtos.AuthResponse response = new AuthDtos.AuthResponse();
        response.setAccessToken(pair.getAccessToken());
        response.setRefreshToken(pair.getRefreshToken());
        response.setTokenType(pair.getTokenType());
        response.setExpiresIn(pair.getExpiresIn());
        response.setRefreshExpiresIn(pair.getRefreshExpiresIn());
        response.setUser(meView(user, ctx));
        return response;
    }

    private AuthDtos.MeView meView(UserRow user, ScopeContext ctx) {
        AuthDtos.MeView view = new AuthDtos.MeView();
        view.setId(user.getId().toString());
        view.setEmployeeNo(user.getEmployeeNo());
        view.setName(user.getName());
        view.setPhone(maskPhone(user.getPhone()));
        view.setEmail(user.getEmail());
        view.setDeptId(String.valueOf(user.getDeptId()));
        view.setDeptCode(ctx.deptCode());
        DepartmentRow dept = departmentRepository.findRaw(user.getDeptId());
        view.setDeptName(dept == null ? null : dept.getName());
        view.setPosition(user.getPosition());
        view.setLevel(user.getLevel());
        view.setStatus(user.getStatus());
        view.setOperatorId(user.getOperatorId() == null ? null : user.getOperatorId().toString());

        List<String> roles = new ArrayList<>(ctx.roleCodes());
        roles.sort(String::compareTo);
        view.setRoles(roles);

        List<AuthDtos.PermissionView> permissions = new ArrayList<>();
        for (Map.Entry<String, ScopeType> entry : ctx.permScopes().entrySet()) {
            permissions.add(new AuthDtos.PermissionView(entry.getKey(), entry.getValue().dbValue()));
        }
        permissions.sort((a, b) -> a.getCode().compareTo(b.getCode()));
        view.setPermissions(permissions);
        view.setMenus(buildMenus(ctx));
        return view;
    }

    private List<AuthDtos.MenuView> buildMenus(ScopeContext ctx) {
        List<AuthDtos.MenuView> menus = new ArrayList<>();
        if (ctx.hasPermission(PermCode.ORG_MANAGE)) {
            menus.add(new AuthDtos.MenuView("org.departments", "部門管理", "/org/departments", PermCode.ORG_MANAGE));
            menus.add(new AuthDtos.MenuView("org.users", "用戶管理", "/org/users", PermCode.ORG_MANAGE));
            menus.add(new AuthDtos.MenuView("org.roles", "角色權限", "/org/roles", PermCode.ORG_MANAGE));
        }
        if (ctx.hasPermission(PermCode.ORG_READ)) {
            menus.add(new AuthDtos.MenuView("org.profile", "我的資料", "/profile", PermCode.ORG_READ));
        }
        if (ctx.hasPermission(PermCode.APPROVAL_READ)) {
            menus.add(new AuthDtos.MenuView("approvals", "待辦中心", "/approvals", PermCode.APPROVAL_READ));
        }
        if (ctx.hasPermission(PermCode.WORKSHEET_READ)) {
            menus.add(new AuthDtos.MenuView("worksheets", "施工單", "/worksheets", PermCode.WORKSHEET_READ));
            menus.add(new AuthDtos.MenuView("mobile.tasks", "我的任務（手機）", "/m", PermCode.WORKSHEET_READ));
        }
        if (ctx.hasPermission(PermCode.QUOTATION_READ)) {
            menus.add(new AuthDtos.MenuView("quotations", "報價單", "/billing/quotations",
                    PermCode.QUOTATION_READ));
        }
        if (ctx.hasPermission(PermCode.FIN_SO_READ) || ctx.hasPermission(PermCode.INVOICE_READ)) {
            menus.add(new AuthDtos.MenuView("invoices", "發票 / 銷售訂單", "/billing/invoices",
                    ctx.hasPermission(PermCode.INVOICE_READ) ? PermCode.INVOICE_READ : PermCode.FIN_SO_READ));
        }
        return menus;
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 3);
    }
}
