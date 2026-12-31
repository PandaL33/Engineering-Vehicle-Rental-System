package hk.evr.app.api.m2;

import hk.evr.app.api.dto.MasterDataDtos;
import hk.evr.app.service.OperatorService;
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

/** 機手档案与证件（F-701/F-702）。 */
@RestController
@RequestMapping("/api/v1/operators")
public class OperatorController {

    private final OperatorService operatorService;

    public OperatorController(OperatorService operatorService) {
        this.operatorService = operatorService;
    }

    @GetMapping
    @RequirePermission(PermCode.OPERATOR_READ)
    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_READ)
    public Result<List<MasterDataDtos.OperatorView>> list(@RequestParam(name = "q", required = false) String q,
                                                          @RequestParam(name = "level", required = false) String level,
                                                          @RequestParam(name = "status", required = false) String status,
                                                          @RequestParam(name = "page", defaultValue = "1") int page,
                                                          @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        return Result.page(operatorService.list(q, level, status, safePage, safeSize), safePage, safeSize,
                operatorService.count(q, level, status), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}")
    @RequirePermission(PermCode.OPERATOR_READ)
    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_READ)
    public Result<MasterDataDtos.OperatorView> get(@PathVariable String id) {
        return Result.ok(operatorService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping
    @RequirePermission(PermCode.OPERATOR_UPDATE)
    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_UPDATE)
    public Result<MasterDataDtos.OperatorView> create(@Valid @RequestBody MasterDataDtos.OperatorCreate req) {
        return Result.ok(operatorService.create(req), RequestContext.currentRequestId());
    }

    @PatchMapping("/{id}")
    @RequirePermission(PermCode.OPERATOR_UPDATE)
    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_UPDATE)
    public Result<MasterDataDtos.OperatorView> update(@PathVariable String id,
                                                      @Valid @RequestBody MasterDataDtos.OperatorUpdate req) {
        return Result.ok(operatorService.update(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/licenses")
    @RequirePermission(PermCode.OPERATOR_UPDATE)
    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_UPDATE)
    public Result<MasterDataDtos.LicenseView> addLicense(@PathVariable String id,
                                                         @Valid @RequestBody MasterDataDtos.LicenseCreate req) {
        return Result.ok(operatorService.addLicense(UUID.fromString(id), req),
                RequestContext.currentRequestId());
    }
}
