package hk.evr.app.api.org;

import hk.evr.app.api.dto.DepartmentDtos;
import hk.evr.app.service.DepartmentService;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;
import java.util.UUID;

/** 部门管理（F-1601）。 */
@RestController
@RequestMapping("/api/v1/departments")
public class DepartmentController {

    private final DepartmentService departmentService;

    public DepartmentController(DepartmentService departmentService) {
        this.departmentService = departmentService;
    }

    @GetMapping
    @RequirePermission(PermCode.ORG_READ)
    @DataScope(resource = Resource.DEPARTMENT, perm = PermCode.ORG_READ)
    public Result<List<DepartmentDtos.View>> list(
            @RequestParam(name = "activeOnly", defaultValue = "false") boolean activeOnly) {
        return Result.ok(departmentService.list(activeOnly), RequestContext.currentRequestId());
    }

    @PostMapping
    @RequirePermission(PermCode.ORG_MANAGE)
    @DataScope(resource = Resource.DEPARTMENT, perm = PermCode.ORG_MANAGE)
    public Result<DepartmentDtos.View> create(@Valid @RequestBody DepartmentDtos.CreateRequest request) {
        return Result.ok(departmentService.create(request), RequestContext.currentRequestId());
    }

    @PatchMapping("/{id}")
    @RequirePermission(PermCode.ORG_MANAGE)
    @DataScope(resource = Resource.DEPARTMENT, perm = PermCode.ORG_MANAGE)
    public Result<DepartmentDtos.View> update(@PathVariable String id,
                                             @Valid @RequestBody DepartmentDtos.UpdateRequest request) {
        return Result.ok(departmentService.update(UUID.fromString(id), request),
                RequestContext.currentRequestId());
    }
}
