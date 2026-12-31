package hk.evr.app.api.m2;

import hk.evr.app.api.dto.OrderDtos;
import hk.evr.app.service.ShortageService;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 泵車缺口告警（F-1701）。 */
@RestController
@RequestMapping("/api/v1/alerts")
public class AlertController {

    private final ShortageService shortageService;

    public AlertController(ShortageService shortageService) {
        this.shortageService = shortageService;
    }

    @GetMapping("/shortage")
    @RequirePermission(PermCode.ALERT_READ)
    @DataScope(resource = Resource.SHORTAGE_ALERT, perm = PermCode.ALERT_READ)
    public Result<List<OrderDtos.ShortageView>> shortage() {
        return Result.ok(shortageService.pending(), RequestContext.currentRequestId());
    }
}
