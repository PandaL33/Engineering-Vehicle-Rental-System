package hk.evr.app.api.m2;

import hk.evr.app.api.dto.OrderDtos;
import hk.evr.app.service.DepartmentTaskService;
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
import java.util.UUID;

/** 四部门任务（§4.5）：安排、确认、驳回。 */
@RestController
@RequestMapping("/api/v1/department-tasks")
public class DepartmentTaskController {

    private final DepartmentTaskService taskService;

    public DepartmentTaskController(DepartmentTaskService taskService) {
        this.taskService = taskService;
    }

    @GetMapping
    @RequirePermission(PermCode.TASK_READ)
    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_READ)
    public Result<List<OrderDtos.TaskView>> list(@RequestParam(name = "deptCode", required = false) String deptCode,
                                                 @RequestParam(name = "status", required = false) String status,
                                                 @RequestParam(name = "orderId", required = false) String orderId,
                                                 @RequestParam(name = "workDate", required = false)
                                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
                                                 @RequestParam(name = "page", defaultValue = "1") int page,
                                                 @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        UUID order = orderId == null || orderId.isBlank() ? null : UUID.fromString(orderId);
        return Result.page(taskService.list(deptCode, status, order, workDate, safePage, safeSize), safePage,
                safeSize, taskService.count(deptCode, status, order, workDate), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}")
    @RequirePermission(PermCode.TASK_READ)
    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_READ)
    public Result<OrderDtos.TaskView> get(@PathVariable String id) {
        return Result.ok(taskService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @GetMapping("/by-order/{orderId}")
    @RequirePermission(PermCode.TASK_READ)
    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_READ)
    public Result<List<OrderDtos.TaskView>> byOrder(@PathVariable String orderId) {
        return Result.ok(taskService.byOrder(UUID.fromString(orderId)), RequestContext.currentRequestId());
    }

    @PatchMapping("/{id}")
    @RequirePermission(PermCode.TASK_UPDATE)
    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_UPDATE)
    public Result<OrderDtos.TaskView> update(@PathVariable String id,
                                             @Valid @RequestBody OrderDtos.TaskUpdateRequest req) {
        return Result.ok(taskService.update(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/confirm")
    @RequirePermission(PermCode.TASK_APPROVE)
    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_APPROVE)
    public Result<OrderDtos.TaskView> confirm(@PathVariable String id) {
        return Result.ok(taskService.confirm(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/reject")
    @RequirePermission(PermCode.TASK_APPROVE)
    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_APPROVE)
    public Result<OrderDtos.TaskView> reject(@PathVariable String id,
                                             @Valid @RequestBody OrderDtos.RejectRequest req) {
        return Result.ok(taskService.reject(UUID.fromString(id), req.getReason()),
                RequestContext.currentRequestId());
    }
}
