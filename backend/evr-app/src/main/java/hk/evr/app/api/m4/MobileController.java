package hk.evr.app.api.m4;

import hk.evr.app.api.dto.WorksheetDtos;
import hk.evr.app.service.WorksheetService;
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

/** 移动端聚合入口（§3.6）：我的任务（派工 + 施工單状态）。 */
@RestController
@RequestMapping("/api/v1/m")
public class MobileController {

    private final WorksheetService worksheetService;

    public MobileController(WorksheetService worksheetService) {
        this.worksheetService = worksheetService;
    }

    @GetMapping("/tasks")
    @RequirePermission(PermCode.WORKSHEET_READ)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_READ)
    public Result<List<WorksheetDtos.MobileTaskView>> tasks() {
        return Result.ok(worksheetService.myTasks(), RequestContext.currentRequestId());
    }
}
