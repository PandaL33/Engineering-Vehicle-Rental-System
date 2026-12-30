package hk.evr.app.api.org;

import hk.evr.app.api.dto.DictItemDto;
import hk.evr.app.service.DictService;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 字典查询（岗位等下拉数据）。 */
@RestController
@RequestMapping("/api/v1/dict-items")
public class DictController {

    private final DictService dictService;

    public DictController(DictService dictService) {
        this.dictService = dictService;
    }

    @GetMapping
    @RequirePermission(PermCode.ORG_READ)
    @DataScope(resource = Resource.DICT_ITEM, perm = PermCode.ORG_READ)
    public Result<List<DictItemDto>> byType(@RequestParam(name = "type") String type,
                                            @RequestParam(name = "activeOnly", defaultValue = "true") boolean activeOnly) {
        return Result.ok(dictService.byType(type, activeOnly), RequestContext.currentRequestId());
    }
}
