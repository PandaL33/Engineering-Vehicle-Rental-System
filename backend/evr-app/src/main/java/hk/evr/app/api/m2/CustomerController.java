package hk.evr.app.api.m2;

import hk.evr.app.api.dto.MasterDataDtos;
import hk.evr.app.service.CustomerService;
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

/** 客户档案（F-101/F-102）。 */
@RestController
@RequestMapping("/api/v1/customers")
public class CustomerController {

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @GetMapping
    @RequirePermission(PermCode.CUSTOMER_READ)
    @DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_READ)
    public Result<List<MasterDataDtos.CustomerView>> list(@RequestParam(name = "q", required = false) String q,
                                                          @RequestParam(name = "page", defaultValue = "1") int page,
                                                          @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        return Result.page(customerService.list(q, safePage, safeSize), safePage, safeSize,
                customerService.count(q), RequestContext.currentRequestId());
    }

    @GetMapping("/check-duplicate")
    @RequirePermission(PermCode.CUSTOMER_READ)
    @DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_READ)
    public Result<List<MasterDataDtos.DuplicateHit>> checkDuplicate(
            @RequestParam(name = "name", required = false) String name,
            @RequestParam(name = "phone", required = false) String phone) {
        return Result.ok(customerService.duplicates(name, phone), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}")
    @RequirePermission(PermCode.CUSTOMER_READ)
    @DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_READ)
    public Result<MasterDataDtos.CustomerView> get(@PathVariable String id) {
        return Result.ok(customerService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping
    @RequirePermission(PermCode.CUSTOMER_CREATE)
    @DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_CREATE)
    public Result<MasterDataDtos.CustomerView> create(@Valid @RequestBody MasterDataDtos.CustomerCreate req) {
        return Result.ok(customerService.create(req), RequestContext.currentRequestId());
    }

    @PatchMapping("/{id}")
    @RequirePermission(PermCode.CUSTOMER_UPDATE)
    @DataScope(resource = Resource.CUSTOMER, perm = PermCode.CUSTOMER_UPDATE)
    public Result<MasterDataDtos.CustomerView> update(@PathVariable String id,
                                                      @Valid @RequestBody MasterDataDtos.CustomerUpdate req) {
        return Result.ok(customerService.update(UUID.fromString(id), req), RequestContext.currentRequestId());
    }
}
