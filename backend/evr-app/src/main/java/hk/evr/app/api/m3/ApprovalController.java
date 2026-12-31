package hk.evr.app.api.m3;

import hk.evr.app.api.dto.ApprovalDtos;
import hk.evr.app.service.ApprovalService;
import hk.evr.app.service.DecideResult;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import hk.evr.domain.workflow.ApprovalDecision;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 审批中心（§4.8）：待办、通过/驳回、升级后恢复。
 *
 * <p>归属校验统一在 {@code ActionGuard}（B-03）；代审仅 ADMIN 且必须填 {@code proxyReason}，
 * 审计 {@code actor_id} 恒为真实操作者。
 */
@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {

    private final ApprovalService approvalService;

    public ApprovalController(ApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    @GetMapping("/inbox")
    @RequirePermission(PermCode.APPROVAL_READ)
    @DataScope(resource = Resource.ORDER, perm = PermCode.APPROVAL_READ)
    public Result<List<ApprovalDtos.InboxItem>> inbox() {
        return Result.ok(approvalService.inbox(), RequestContext.currentRequestId());
    }

    @GetMapping("/instances/{id}")
    @RequirePermission(PermCode.APPROVAL_READ)
    @DataScope(resource = Resource.ORDER, perm = PermCode.APPROVAL_READ)
    public Result<ApprovalDtos.InstanceView> get(@PathVariable String id) {
        return Result.ok(approvalService.view(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping("/tasks/{id}/approve")
    @RequirePermission(PermCode.APPROVAL_DECIDE)
    @DataScope(resource = Resource.ORDER, perm = PermCode.APPROVAL_DECIDE)
    public Result<ApprovalDtos.InstanceView> approve(@PathVariable String id,
                                                     @RequestBody(required = false) ApprovalDtos.DecideRequest req) {
        DecideResult result = approvalService.decide(UUID.fromString(id), ApprovalDecision.APPROVED,
                req == null ? null : req.getNote(), req == null ? null : req.getProxyReason());
        assertNoEscalation(result);
        return Result.ok(approvalService.view(result.instanceId()), RequestContext.currentRequestId());
    }

    @PostMapping("/tasks/{id}/reject")
    @RequirePermission(PermCode.APPROVAL_DECIDE)
    @DataScope(resource = Resource.ORDER, perm = PermCode.APPROVAL_DECIDE)
    public Result<ApprovalDtos.InstanceView> reject(@PathVariable String id,
                                                    @RequestBody(required = false) ApprovalDtos.DecideRequest req) {
        DecideResult result = approvalService.decide(UUID.fromString(id), ApprovalDecision.REJECTED,
                req == null ? null : req.getNote(), req == null ? null : req.getProxyReason());
        assertNoEscalation(result);
        return Result.ok(approvalService.view(result.instanceId()), RequestContext.currentRequestId());
    }

    /** R-1/R-3：升级/超时后的唯一恢复入口；{@code /reassign} 为同义别名。 */
    @PostMapping({"/instances/{id}/resume", "/instances/{id}/reassign"})
    @RequirePermission(PermCode.APPROVAL_RESUME)
    @DataScope(resource = Resource.ORDER, perm = PermCode.APPROVAL_RESUME)
    public Result<ApprovalDtos.InstanceView> resume(@PathVariable String id,
                                                    @RequestBody ApprovalDtos.ResumeRequest req) {
        String reason = req == null ? null : req.getReason();
        return Result.ok(approvalService.resume(UUID.fromString(id), reason),
                RequestContext.currentRequestId());
    }

    /** 审批已记录，但实例缺签：返回 409 并说明"已生效 + 已升级"，避免用户重复点击。 */
    private void assertNoEscalation(DecideResult result) {
        if (result.needsEscalation()) {
            throw new BizException(ErrorCode.BIZ_409_COUNTERSIGN_ESCALATED);
        }
    }
}
