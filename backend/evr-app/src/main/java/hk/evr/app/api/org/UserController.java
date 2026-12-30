package hk.evr.app.api.org;

import hk.evr.app.api.dto.UserDtos;
import hk.evr.app.service.UserService;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;
import java.util.UUID;

/** 用户管理（F-1601）：唯一部门、岗位、启停、角色授予。 */
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @RequirePermission(PermCode.ORG_READ)
    @DataScope(resource = Resource.USER, perm = PermCode.ORG_READ)
    public Result<List<UserDtos.View>> list(@RequestParam(name = "deptId", required = false) String deptId,
                                            @RequestParam(name = "q", required = false) String q,
                                            @RequestParam(name = "status", required = false) String status,
                                            @RequestParam(name = "level", required = false) String level,
                                            @RequestParam(name = "page", defaultValue = "1") int page,
                                            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        UUID dept = deptId == null || deptId.isBlank() ? null : UUID.fromString(deptId);
        List<UserDtos.View> items = userService.list(dept, q, status, level, safePage, safeSize);
        long total = userService.count(dept, q, status, level);
        return Result.page(items, safePage, safeSize, total, RequestContext.currentRequestId());
    }

    @GetMapping("/{id}")
    @RequirePermission(PermCode.ORG_READ)
    @DataScope(resource = Resource.USER, perm = PermCode.ORG_READ)
    public Result<UserDtos.View> get(@PathVariable String id) {
        return Result.ok(userService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping
    @RequirePermission(PermCode.ORG_MANAGE)
    @DataScope(resource = Resource.USER, perm = PermCode.ORG_MANAGE)
    public Result<UserDtos.View> create(@Valid @RequestBody UserDtos.CreateRequest request) {
        return Result.ok(userService.create(request), RequestContext.currentRequestId());
    }

    @PatchMapping("/{id}")
    @RequirePermission(PermCode.ORG_MANAGE)
    @DataScope(resource = Resource.USER, perm = PermCode.ORG_MANAGE)
    public Result<UserDtos.View> update(@PathVariable String id,
                                        @Valid @RequestBody UserDtos.UpdateRequest request) {
        return Result.ok(userService.update(UUID.fromString(id), request), RequestContext.currentRequestId());
    }

    @PutMapping("/{id}/roles")
    @RequirePermission(PermCode.ORG_MANAGE)
    @DataScope(resource = Resource.USER, perm = PermCode.ORG_MANAGE)
    public Result<UserDtos.View> assignRoles(@PathVariable String id,
                                             @Valid @RequestBody UserDtos.AssignRolesRequest request) {
        return Result.ok(userService.assignRoles(UUID.fromString(id), request),
                RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/reset-password")
    @RequirePermission(PermCode.ORG_MANAGE)
    @DataScope(resource = Resource.USER, perm = PermCode.ORG_MANAGE)
    public Result<Void> resetPassword(@PathVariable String id,
                                      @Valid @RequestBody UserDtos.ResetPasswordRequest request) {
        userService.resetPassword(UUID.fromString(id), request);
        return Result.ok(null, RequestContext.currentRequestId());
    }
}
