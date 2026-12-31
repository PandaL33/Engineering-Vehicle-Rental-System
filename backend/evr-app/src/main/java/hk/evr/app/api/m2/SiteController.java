package hk.evr.app.api.m2;

import hk.evr.app.api.dto.MasterDataDtos;
import hk.evr.app.service.SiteService;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import org.springframework.web.bind.annotation.DeleteMapping;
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

/** 地盤档案与機手黑名单（F-801/F-802）。 */
@RestController
@RequestMapping("/api/v1/sites")
public class SiteController {

    private final SiteService siteService;

    public SiteController(SiteService siteService) {
        this.siteService = siteService;
    }

    @GetMapping
    @RequirePermission(PermCode.SITE_READ)
    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_READ)
    public Result<List<MasterDataDtos.SiteView>> list(@RequestParam(name = "customerId", required = false) String customerId,
                                                      @RequestParam(name = "q", required = false) String q,
                                                      @RequestParam(name = "page", defaultValue = "1") int page,
                                                      @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        UUID customer = customerId == null || customerId.isBlank() ? null : UUID.fromString(customerId);
        return Result.page(siteService.list(customer, q, safePage, safeSize), safePage, safeSize,
                siteService.count(customer, q), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}")
    @RequirePermission(PermCode.SITE_READ)
    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_READ)
    public Result<MasterDataDtos.SiteView> get(@PathVariable String id) {
        return Result.ok(siteService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping
    @RequirePermission(PermCode.SITE_UPDATE)
    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_UPDATE)
    public Result<MasterDataDtos.SiteView> create(@Valid @RequestBody MasterDataDtos.SiteCreate req) {
        return Result.ok(siteService.create(req), RequestContext.currentRequestId());
    }

    @PatchMapping("/{id}")
    @RequirePermission(PermCode.SITE_UPDATE)
    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_UPDATE)
    public Result<MasterDataDtos.SiteView> update(@PathVariable String id,
                                                  @Valid @RequestBody MasterDataDtos.SiteUpdate req) {
        return Result.ok(siteService.update(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}/blacklist")
    @RequirePermission(PermCode.SITE_READ)
    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_READ)
    public Result<List<MasterDataDtos.BlacklistView>> blacklist(@PathVariable String id) {
        return Result.ok(siteService.blacklist(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/blacklist")
    @RequirePermission(PermCode.SITE_BLACKLIST)
    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_BLACKLIST)
    public Result<MasterDataDtos.BlacklistView> addBlacklist(@PathVariable String id,
                                                             @Valid @RequestBody MasterDataDtos.BlacklistCreate req) {
        return Result.ok(siteService.addBlacklist(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @DeleteMapping("/{id}/blacklist/{blacklistId}")
    @RequirePermission(PermCode.SITE_BLACKLIST)
    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_BLACKLIST)
    public Result<Void> releaseBlacklist(@PathVariable String id, @PathVariable String blacklistId) {
        siteService.releaseBlacklist(UUID.fromString(id), UUID.fromString(blacklistId));
        return Result.ok(null, RequestContext.currentRequestId());
    }
}
