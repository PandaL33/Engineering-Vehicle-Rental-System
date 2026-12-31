package hk.evr.app.api.m2;

import hk.evr.app.api.dto.MasterDataDtos;
import hk.evr.app.service.PumpService;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 泵車台账、状态与维修（F-601/F-602/F-603）。 */
@RestController
@RequestMapping("/api/v1/pumps")
public class PumpController {

    private final PumpService pumpService;

    public PumpController(PumpService pumpService) {
        this.pumpService = pumpService;
    }

    @GetMapping
    @RequirePermission(PermCode.PUMP_READ)
    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ)
    public Result<List<MasterDataDtos.PumpView>> list(@RequestParam(name = "q", required = false) String q,
                                                      @RequestParam(name = "adminStatus", required = false) String adminStatus,
                                                      @RequestParam(name = "modelId", required = false) String modelId,
                                                      @RequestParam(name = "page", defaultValue = "1") int page,
                                                      @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        UUID model = modelId == null || modelId.isBlank() ? null : UUID.fromString(modelId);
        return Result.page(pumpService.list(q, adminStatus, model, safePage, safeSize), safePage, safeSize,
                pumpService.count(q, adminStatus, model), RequestContext.currentRequestId());
    }

    @GetMapping("/models")
    @RequirePermission(PermCode.PUMP_READ)
    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ)
    public Result<List<MasterDataDtos.PumpView>> models() {
        return Result.ok(pumpService.models(), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}")
    @RequirePermission(PermCode.PUMP_READ)
    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ)
    public Result<MasterDataDtos.PumpView> get(@PathVariable String id) {
        return Result.ok(pumpService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping
    @RequirePermission(PermCode.PUMP_UPDATE)
    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_UPDATE)
    public Result<MasterDataDtos.PumpView> create(@Valid @RequestBody MasterDataDtos.PumpCreate req) {
        return Result.ok(pumpService.create(req), RequestContext.currentRequestId());
    }

    @PatchMapping("/{id}")
    @RequirePermission(PermCode.PUMP_UPDATE)
    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_UPDATE)
    public Result<MasterDataDtos.PumpView> update(@PathVariable String id,
                                                  @Valid @RequestBody MasterDataDtos.PumpUpdate req) {
        return Result.ok(pumpService.update(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/status")
    @RequirePermission(PermCode.PUMP_STATUS)
    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_STATUS)
    public Result<MasterDataDtos.PumpView> changeStatus(@PathVariable String id,
                                                        @Valid @RequestBody MasterDataDtos.PumpStatusRequest req) {
        return Result.ok(pumpService.changeStatus(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}/status-log")
    @RequirePermission(PermCode.PUMP_READ)
    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ)
    public Result<List<Map<String, Object>>> statusLog(@PathVariable String id) {
        return Result.ok(pumpService.statusLog(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}/calendar")
    @RequirePermission(PermCode.PUMP_READ)
    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ)
    public Result<List<Map<String, Object>>> calendar(
            @PathVariable String id,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return Result.ok(pumpService.calendar(UUID.fromString(id), from, to), RequestContext.currentRequestId());
    }

    @GetMapping("/maintenance")
    @RequirePermission(PermCode.PUMP_MAINTENANCE)
    @DataScope(resource = Resource.MAINTENANCE_ORDER, perm = PermCode.PUMP_MAINTENANCE)
    public Result<List<MasterDataDtos.MaintenanceView>> maintenanceList(
            @RequestParam(name = "pumpId", required = false) String pumpId,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        UUID pump = pumpId == null || pumpId.isBlank() ? null : UUID.fromString(pumpId);
        return Result.ok(pumpService.maintenanceList(pump, status, safePage, safeSize),
                RequestContext.currentRequestId());
    }

    @PostMapping("/maintenance")
    @RequirePermission(PermCode.PUMP_MAINTENANCE)
    @DataScope(resource = Resource.MAINTENANCE_ORDER, perm = PermCode.PUMP_MAINTENANCE)
    public Result<MasterDataDtos.MaintenanceView> createMaintenance(
            @Valid @RequestBody MasterDataDtos.MaintenanceCreate req) {
        return Result.ok(pumpService.createMaintenance(req), RequestContext.currentRequestId());
    }

    @PatchMapping("/maintenance/{id}")
    @RequirePermission(PermCode.PUMP_MAINTENANCE)
    @DataScope(resource = Resource.MAINTENANCE_ORDER, perm = PermCode.PUMP_MAINTENANCE)
    public Result<MasterDataDtos.MaintenanceView> updateMaintenance(
            @PathVariable String id, @Valid @RequestBody MasterDataDtos.MaintenanceUpdate req) {
        return Result.ok(pumpService.updateMaintenance(UUID.fromString(id), req),
                RequestContext.currentRequestId());
    }
}
