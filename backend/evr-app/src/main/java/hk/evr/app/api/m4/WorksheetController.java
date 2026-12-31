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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;
import java.util.UUID;

/** 施工單（§3.6）：三步建单、绑照片、提交、AP-7 审核与管理者重开。 */
@RestController
@RequestMapping("/api/v1/worksheets")
public class WorksheetController {

    private final WorksheetService worksheetService;

    public WorksheetController(WorksheetService worksheetService) {
        this.worksheetService = worksheetService;
    }

    @GetMapping
    @RequirePermission(PermCode.WORKSHEET_READ)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_READ)
    public Result<List<WorksheetDtos.WorksheetView>> list(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "orderId", required = false) String orderId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        return Result.page(worksheetService.list(status, orderId, safePage, safeSize), safePage, safeSize,
                worksheetService.count(status, orderId), RequestContext.currentRequestId());
    }

    @GetMapping("/my")
    @RequirePermission(PermCode.WORKSHEET_READ)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_READ)
    public Result<List<WorksheetDtos.MobileTaskView>> myTasks() {
        return Result.ok(worksheetService.myTasks(), RequestContext.currentRequestId());
    }

    @GetMapping("/materials")
    @RequirePermission(PermCode.MATERIAL_READ)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.MATERIAL_READ)
    public Result<List<WorksheetDtos.MaterialOption>> materials() {
        return Result.ok(worksheetService.materialOptions(), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}")
    @RequirePermission(PermCode.WORKSHEET_READ)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_READ)
    public Result<WorksheetDtos.WorksheetView> get(@PathVariable String id) {
        return Result.ok(worksheetService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    /** 建草稿；Idempotency-Key 命中即返回既有单据（移动端离线队列重放）。 */
    @PostMapping
    @RequirePermission(PermCode.WORKSHEET_CREATE)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_CREATE)
    public Result<WorksheetDtos.WorksheetView> create(
            @Valid @RequestBody WorksheetDtos.CreateRequest req,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.ok(worksheetService.create(req, idempotencyKey), RequestContext.currentRequestId());
    }

    @PatchMapping("/{id}")
    @RequirePermission(PermCode.WORKSHEET_UPDATE)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_UPDATE)
    public Result<WorksheetDtos.WorksheetView> update(@PathVariable String id,
                                                      @Valid @RequestBody WorksheetDtos.UpdateRequest req) {
        return Result.ok(worksheetService.update(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/photos")
    @RequirePermission(PermCode.WORKSHEET_UPDATE)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_UPDATE)
    public Result<WorksheetDtos.WorksheetView> bindPhotos(@PathVariable String id,
                                                          @RequestBody WorksheetDtos.PhotoRequest req) {
        return Result.ok(worksheetService.bindPhotos(UUID.fromString(id), req),
                RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/submit")
    @RequirePermission(PermCode.WORKSHEET_SUBMIT)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_SUBMIT)
    public Result<WorksheetDtos.WorksheetView> submit(@PathVariable String id,
                                                      @RequestBody WorksheetDtos.SubmitRequest req) {
        return Result.ok(worksheetService.submit(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/review")
    @RequirePermission(PermCode.WORKSHEET_APPROVE)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_APPROVE)
    public Result<WorksheetDtos.WorksheetView> review(@PathVariable String id,
                                                      @RequestBody WorksheetDtos.ReviewRequest req) {
        return Result.ok(worksheetService.review(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/reopen")
    @RequirePermission(PermCode.WORKSHEET_REOPEN)
    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_REOPEN)
    public Result<WorksheetDtos.WorksheetView> reopen(@PathVariable String id,
                                                      @RequestBody WorksheetDtos.ReasonRequest req) {
        return Result.ok(worksheetService.reopen(UUID.fromString(id), req), RequestContext.currentRequestId());
    }
}
