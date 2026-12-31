package hk.evr.app.api.m2;

import hk.evr.app.api.dto.OrderDtos;
import hk.evr.app.service.DispatchService;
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

/** 派工派車（§4.4）：候选 → 派工 → 審核/駁回 → 駁喉工。 */
@RestController
@RequestMapping("/api/v1/dispatch")
public class DispatchController {

    private final DispatchService dispatchService;

    public DispatchController(DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @GetMapping("/candidates")
    @RequirePermission(PermCode.DISPATCH_READ)
    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    public Result<OrderDtos.CandidateResult> candidates(@RequestParam("requirementId") String requirementId) {
        return Result.ok(dispatchService.candidates(UUID.fromString(requirementId)),
                RequestContext.currentRequestId());
    }

    @PostMapping("/assignments")
    @RequirePermission(PermCode.DISPATCH_ASSIGN)
    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_ASSIGN)
    public Result<OrderDtos.AssignmentView> assign(@Valid @RequestBody OrderDtos.AssignRequest req) {
        return Result.ok(dispatchService.assign(req), RequestContext.currentRequestId());
    }

    @PatchMapping("/assignments/{id}")
    @RequirePermission(PermCode.DISPATCH_ASSIGN)
    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_ASSIGN)
    public Result<OrderDtos.AssignmentView> update(@PathVariable String id,
                                                   @Valid @RequestBody OrderDtos.AssignUpdateRequest req) {
        return Result.ok(dispatchService.updateAssignment(UUID.fromString(id), req),
                RequestContext.currentRequestId());
    }

    @DeleteMapping("/assignments/{id}")
    @RequirePermission(PermCode.DISPATCH_ASSIGN)
    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_ASSIGN)
    public Result<Void> delete(@PathVariable String id) {
        dispatchService.deleteAssignment(UUID.fromString(id));
        return Result.ok(null, RequestContext.currentRequestId());
    }

    @GetMapping("/orders/{orderId}/assignments")
    @RequirePermission(PermCode.DISPATCH_READ)
    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    public Result<List<OrderDtos.AssignmentView>> assignments(@PathVariable String orderId) {
        return Result.ok(dispatchService.assignmentsOfOrder(UUID.fromString(orderId)).stream()
                .map(a -> dispatchService.toAssignmentView(a, true))
                .collect(java.util.stream.Collectors.toList()), RequestContext.currentRequestId());
    }

    @PostMapping("/orders/{orderId}/resubmit")
    @RequirePermission(PermCode.DISPATCH_ASSIGN)
    @DataScope(resource = Resource.ORDER, perm = PermCode.DISPATCH_ASSIGN)
    public Result<OrderDtos.ResubmitResult> resubmit(@PathVariable String orderId,
                                                     @Valid @RequestBody OrderDtos.ResubmitRequest req) {
        return Result.ok(dispatchService.resubmit(UUID.fromString(orderId), req),
                RequestContext.currentRequestId());
    }

    @PostMapping("/orders/{orderId}/approve")
    @RequirePermission(PermCode.DISPATCH_APPROVE)
    @DataScope(resource = Resource.ORDER, perm = PermCode.DISPATCH_APPROVE)
    public Result<List<OrderDtos.AssignmentView>> approve(@PathVariable String orderId,
                                                          @RequestBody(required = false) OrderDtos.ApproveRequest req) {
        return Result.ok(dispatchService.approve(UUID.fromString(orderId)), RequestContext.currentRequestId());
    }

    @PostMapping("/orders/{orderId}/reject")
    @RequirePermission(PermCode.DISPATCH_APPROVE)
    @DataScope(resource = Resource.ORDER, perm = PermCode.DISPATCH_APPROVE)
    public Result<OrderDtos.OrderView> reject(@PathVariable String orderId,
                                              @Valid @RequestBody OrderDtos.RejectRequest req) {
        return Result.ok(dispatchService.reject(UUID.fromString(orderId), req.getReason()),
                RequestContext.currentRequestId());
    }

    @PostMapping("/assignments/{id}/hose-workers")
    @RequirePermission(PermCode.HOSE_ASSIGN)
    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.HOSE_ASSIGN)
    public Result<List<OrderDtos.HoseWorkerView>> addHoseWorker(@PathVariable String id,
                                                                @Valid @RequestBody OrderDtos.HoseWorkerCreate req) {
        return Result.ok(dispatchService.addHoseWorker(UUID.fromString(id), req),
                RequestContext.currentRequestId());
    }

    @DeleteMapping("/assignments/{id}/hose-workers/{operatorId}")
    @RequirePermission(PermCode.HOSE_ASSIGN)
    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.HOSE_ASSIGN)
    public Result<Void> removeHoseWorker(@PathVariable String id, @PathVariable String operatorId) {
        dispatchService.removeHoseWorker(UUID.fromString(id), UUID.fromString(operatorId));
        return Result.ok(null, RequestContext.currentRequestId());
    }
}
