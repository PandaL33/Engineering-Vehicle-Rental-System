package hk.evr.app.api.org;

import hk.evr.app.api.dto.RoleDtos;
import hk.evr.app.service.RoleService;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;
import java.util.UUID;

/** 角色与权限配置（F-1602）。 */
@RestController
@RequestMapping("/api/v1")
public class RoleController {

    private final RoleService roleService;

    public RoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    @GetMapping("/roles")
    @RequirePermission(PermCode.ORG_READ)
    @DataScope(resource = Resource.ROLE, perm = PermCode.ORG_READ)
    public Result<List<RoleDtos.View>> list() {
        return Result.ok(roleService.list(), RequestContext.currentRequestId());
    }

    @GetMapping("/roles/{id}/permissions")
    @RequirePermission(PermCode.ORG_READ)
    @DataScope(resource = Resource.ROLE, perm = PermCode.ORG_READ)
    public Result<List<RoleDtos.PermissionView>> permissions(@PathVariable String id) {
        return Result.ok(roleService.permissions(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PutMapping("/roles/{id}/permissions")
    @RequirePermission(PermCode.ORG_MANAGE)
    @DataScope(resource = Resource.ROLE, perm = PermCode.ORG_MANAGE)
    public Result<List<RoleDtos.PermissionView>> updatePermissions(@PathVariable String id,
                                                                   @Valid @RequestBody RoleDtos.UpdatePermissionsRequest request) {
        return Result.ok(roleService.updatePermissions(UUID.fromString(id), request),
                RequestContext.currentRequestId());
    }

    @GetMapping("/permissions/catalog")
    @RequirePermission(PermCode.ORG_READ)
    @DataScope(resource = Resource.ROLE, perm = PermCode.ORG_READ)
    public Result<List<RoleDtos.CatalogView>> catalog() {
        return Result.ok(roleService.catalog(), RequestContext.currentRequestId());
    }
}
