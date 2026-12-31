package hk.evr.app.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import hk.evr.app.api.dto.ApprovalDtos;
import hk.evr.app.config.ApprovalSlaProperties;
import hk.evr.common.api.RequestContext;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.util.UuidV7;
import hk.evr.domain.order.OrderAction;
import hk.evr.domain.order.OrderStatus;
import hk.evr.domain.workflow.ApprovalCounts;
import hk.evr.domain.workflow.ApprovalDecision;
import hk.evr.domain.workflow.ApprovalNode;
import hk.evr.infra.db.entity.ApprovalInboxRow;
import hk.evr.infra.db.entity.ApprovalInstanceRow;
import hk.evr.infra.db.entity.ApprovalTaskRow;
import hk.evr.infra.db.entity.AssignmentRow;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.DepartmentTaskRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.mapper.OutboxMapper;
import hk.evr.infra.repository.ApprovalInstanceRepository;
import hk.evr.infra.repository.ApprovalTaskRepository;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.DepartmentTaskRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.OrderRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 审批中心（§6.2 / §4.8）。
 *
 * <p>四部门会签的**审批事实**落在 {@code approval_task}；{@code department_task} 仅作执行记录。
 * 关键口径：
 * <ul>
 *   <li>推进前 {@code SELECT ... FOR UPDATE} 锁实例，两个部门同时点通过不会各看到对方 PENDING；</li>
 *   <li>驳回只作废 PENDING 的审批任务（保留曾批准的审批事实），但执行记录全量作废；</li>
 *   <li>缺签（{@code alive < expected}）不在本事务写升级：提交后由独立事务落 ESCALATED + outbox（NB-02）；</li>
 *   <li>升级后的唯一出口是 {@link #resume}：实例回 PENDING + 失联任务重派 + repair_count+1（NC-01）。</li>
 * </ul>
 */
@Service
public class ApprovalService {

    private final ApprovalInstanceRepository instances;
    private final ApprovalTaskRepository taskRepository;
    private final OrderRepository orderRepository;
    private final DispatchRepository dispatchRepository;
    private final DepartmentTaskRepository departmentTaskRepository;
    private final DepartmentRepository departmentRepository;
    private final ApproverResolver approvers;
    private final ActionGuard actionGuard;
    private final DepartmentTaskGuards departmentTaskGuards;
    private final ApprovalSlaProperties sla;
    private final OutboxMapper outboxMapper;
    private final ApplicationEventPublisher events;
    private final ObjectMapper objectMapper;
    /** 单据审批处理器（AP-7～AP-10）；ORDER 仍走本类的会签/单审逻辑。 */
    private final Map<String, ApprovalObjectHandler> objectHandlers = new LinkedHashMap<>();

    public ApprovalService(ApprovalInstanceRepository instances, ApprovalTaskRepository taskRepository,
                           OrderRepository orderRepository, DispatchRepository dispatchRepository,
                           DepartmentTaskRepository departmentTaskRepository,
                           DepartmentRepository departmentRepository, ApproverResolver approvers,
                           ActionGuard actionGuard, DepartmentTaskGuards departmentTaskGuards,
                           ApprovalSlaProperties sla, OutboxMapper outboxMapper,
                           ApplicationEventPublisher events, ObjectMapper objectMapper,
                           List<ApprovalObjectHandler> handlers) {
        this.instances = instances;
        this.taskRepository = taskRepository;
        this.orderRepository = orderRepository;
        this.dispatchRepository = dispatchRepository;
        this.departmentTaskRepository = departmentTaskRepository;
        this.departmentRepository = departmentRepository;
        this.approvers = approvers;
        this.actionGuard = actionGuard;
        this.departmentTaskGuards = departmentTaskGuards;
        this.sla = sla;
        this.outboxMapper = outboxMapper;
        this.events = events;
        this.objectMapper = objectMapper;
        for (ApprovalObjectHandler handler : handlers) {
            objectHandlers.put(handler.objectType(), handler);
        }
    }

    // ---------------- 待办与详情 ----------------

    public List<ApprovalDtos.InboxItem> inbox() {
        ScopeContext ctx = ScopeContextHolder.require();
        OffsetDateTime now = OffsetDateTime.now();
        return taskRepository.inbox(ctx.userId(), 100).stream()
                .map(row -> toInbox(row, now))
                .collect(Collectors.toList());
    }

    public ApprovalDtos.InstanceView view(UUID instanceId) {
        ScopeContext ctx = ScopeContextHolder.require();
        ApprovalInstanceRow instance = instances.findById(instanceId);
        if (instance == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        List<ApprovalInboxRow> rows = taskRepository.byInstance(instanceId);
        boolean visible = ctx.isAdmin() || rows.stream().anyMatch(r ->
                ctx.userId().equals(r.getAssigneeId())
                        || (ctx.deptCode() != null && ctx.deptCode().equals(r.getDeptCode())));
        if (!visible) {
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        ApprovalCounts counts = taskRepository.counts(instanceId, instance.getExpectedTaskCount());
        return toInstanceView(instance, rows, counts);
    }

    // ---------------- 审批决定 ----------------

    @Transactional
    public DecideResult decide(UUID taskId, ApprovalDecision decision, String note, String proxyReason) {
        ScopeContext ctx = ScopeContextHolder.require();
        ActionGuard.TaskClaim claim = actionGuard.claimApprovalTask(taskId, proxyReason);
        ApprovalTaskRow task = claim.task();
        ApprovalInstanceRow instance = instances.selectForUpdate(task.getInstanceId());

        if ("ESCALATED".equals(instance.getStatus())) {
            // NC-01：只有 PENDING 可推进；升级必须显式恢复，否则会绕过"缺签"直接通过
            throw new BizException(ErrorCode.BIZ_409_INSTANCE_ESCALATED);
        }
        if (!"PENDING".equals(instance.getStatus())) {
            throw new BizException(ErrorCode.BIZ_409_INSTANCE_CLOSED);
        }
        if (decision == ApprovalDecision.REJECTED && (note == null || note.isBlank())) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "note", "駁回必須填寫原因與建議調整項");
        }
        boolean countersign = "COUNTERSIGN".equals(instance.getMode());
        // 单据对象（AP-7～AP-10）走处理器：通过前的业务校验必须在落审批事实之前（同 B-1）
        ApprovalObjectHandler objectHandler = handlerOf(instance);
        if (objectHandler != null && decision == ApprovalDecision.APPROVED) {
            objectHandler.beforeApprove(instance.getObjectId(), ctx);
        }
        // B-1：X-06/X-07 等业务校验必须在落审批事实之前执行，否则从待办中心一键通过可绕过部门校验
        List<DepartmentTaskRow> executionRecords = List.of();
        if (countersign && decision == ApprovalDecision.APPROVED) {
            executionRecords = departmentTaskGuards.checkBeforeApprove(instance.getOrderId(),
                    instance.getRoundNo(), task.getDeptCode());
        }
        RequestContext request = RequestContext.get();
        if (!taskRepository.decide(taskId, decision.name(), note, ctx.userId(), claim.proxy(),
                claim.proxy() ? proxyReason : null, request == null ? null : request.ip(),
                request == null ? null : request.userAgent())) {
            throw new BizException(ErrorCode.BIZ_409_TASK_ALREADY_DECIDED);
        }
        if (countersign && decision == ApprovalDecision.APPROVED) {
            // 单一真相源：approval_task 通过后同步执行记录，避免 department_task 仍 PENDING 的双向分叉
            syncExecutionRecords(executionRecords, ctx);
        }

        if (decision == ApprovalDecision.REJECTED) {
            taskRepository.voidPendingOf(instance.getId());
            if (countersign) {
                applyCountersignReject(instance, note, ctx);
            }
            instances.close(instance.getId(), "REJECTED", note, ctx.userId());
            if (objectHandler != null) {
                objectHandler.onRejected(instance.getObjectId(), instance.getRoundNo(), note, ctx);
            }
            ApprovalCounts counts = taskRepository.counts(instance.getId(), instance.getExpectedTaskCount());
            return new DecideResult(instance.getId(), instance.getOrderId(), instance.getNodeCode(),
                    instance.getMode(), "REJECTED", counts, false);
        }

        ApprovalCounts counts = taskRepository.counts(instance.getId(), instance.getExpectedTaskCount());
        if (counts.complete()) {
            if (countersign) {
                applyCountersignApprove(instance, ctx);
            }
            instances.close(instance.getId(), "APPROVED", null, ctx.userId());
            if (objectHandler != null) {
                objectHandler.onApproved(instance.getObjectId(), instance.getRoundNo(), ctx);
            }
            return new DecideResult(instance.getId(), instance.getOrderId(), instance.getNodeCode(),
                    instance.getMode(), "APPROVED", counts, false);
        }
        if (counts.needsEscalation()) {
            // NB-02：主事务只提交审批事实；升级在提交后由 AFTER_COMMIT 监听器独立事务完成
            events.publishEvent(new EscalationRequested(instance.getId(), counts, ctx.userId()));
            return new DecideResult(instance.getId(), instance.getOrderId(), instance.getNodeCode(),
                    instance.getMode(), "PENDING", counts, true);
        }
        return new DecideResult(instance.getId(), instance.getOrderId(), instance.getNodeCode(),
                instance.getMode(), "PENDING", counts, false);
    }

    /** 通过后同步本部门执行记录（department_task 仅执行记录，状态由审批事实驱动）并留 T12–T15 流水。 */
    private void syncExecutionRecords(List<DepartmentTaskRow> rows, ScopeContext ctx) {
        for (DepartmentTaskRow row : rows) {
            if (!"PENDING".equals(row.getStatus()) || !departmentTaskRepository.confirm(row.getId(),
                    ctx.userId())) {
                continue;
            }
            orderRepository.addTransition(row.getOrderId(), OrderStatus.DISPATCHED, OrderStatus.DISPATCHED,
                    departmentTaskGuards.transitionCodeOf(row.getDeptCode()), ctx.userId(), row.getDeptCode(),
                    null, "{}", RequestContext.currentRequestId());
        }
    }

    /** 会签通过：四部门全部 APPROVED → 订单 S6 → S7；派工进入 DEPT_CONFIRMED。 */
    private void applyCountersignApprove(ApprovalInstanceRow instance, ScopeContext ctx) {
        RentalOrderRow order = orderRepository.findRaw(instance.getOrderId());
        if (order == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!OrderStatus.DISPATCHED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "訂單狀態 " + order.getStatus() + " 不可完成部門會簽");
        }
        for (AssignmentRow a : dispatchRepository.systemByOrder(order.getId())) {
            if ("DISPATCHED".equals(a.getStatus())) {
                dispatchRepository.updateStatus(a.getId(), "DISPATCHED", "DEPT_CONFIRMED", ctx.userId());
            }
        }
        orderRepository.updateStatus(order.getId(), OrderStatus.DISPATCHED, OrderStatus.READY,
                salesDeptId(ctx), ctx.userId(), order.getVersion());
        orderRepository.addTransition(order.getId(), OrderStatus.DISPATCHED, OrderStatus.READY,
                OrderAction.DEPT_CONFIRM_ALL.transitionCode(), ctx.userId(), ctx.deptCode(),
                "四部門會簽完成", "{}", RequestContext.currentRequestId());
    }

    /** 会签驳回：执行记录全量作废、订单回 S5（T17），待 T17a 重提开新一轮。 */
    private void applyCountersignReject(ApprovalInstanceRow instance, String reason, ScopeContext ctx) {
        RentalOrderRow order = orderRepository.findRaw(instance.getOrderId());
        if (order == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (!OrderStatus.DISPATCHED.equals(order.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "status",
                    "訂單狀態 " + order.getStatus() + " 不可駁回部門會簽");
        }
        departmentTaskRepository.voidAllByOrderRound(order.getId(), instance.getRoundNo(), ctx.userId());
        for (AssignmentRow a : dispatchRepository.systemByOrder(order.getId())) {
            if ("DISPATCHED".equals(a.getStatus())) {
                dispatchRepository.updateStatus(a.getId(), "DISPATCHED", "PENDING_REVIEW", ctx.userId());
            }
        }
        orderRepository.updateStatus(order.getId(), OrderStatus.DISPATCHED, OrderStatus.ASSIGNED,
                opsDeptId(ctx), ctx.userId(), order.getVersion());
        orderRepository.addTransition(order.getId(), OrderStatus.DISPATCHED, OrderStatus.ASSIGNED,
                OrderAction.DEPT_REJECT.transitionCode(), ctx.userId(), ctx.deptCode(), reason, "{}",
                RequestContext.currentRequestId());
    }

    /** 取单据处理器；ORDER 返回 null（沿用会签/单审逻辑），未注册类型直接失败而不是静默跳过。 */
    private ApprovalObjectHandler handlerOf(ApprovalInstanceRow instance) {
        if (ApprovalEngine.OBJECT_ORDER.equals(instance.getObjectType())) {
            return null;
        }
        ApprovalObjectHandler handler = objectHandlers.get(instance.getObjectType());
        if (handler == null) {
            throw new IllegalStateException("未註冊審批處理器：" + instance.getObjectType());
        }
        return handler;
    }

    // ---------------- 升级与恢复 ----------------

    /** NB-02：独立事务落 ESCALATED + outbox；即使主事务回滚也不会吞掉已记录的问题。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markEscalated(UUID instanceId, ApprovalCounts counts, UUID actor) {
        escalateNow(instanceId, counts, actor);
    }

    private void escalateNow(UUID instanceId, ApprovalCounts counts, UUID actor) {
        try {
            instances.escalate(instanceId, "COUNTERSIGN_INCOMPLETE approved=" + counts.approved()
                    + " alive=" + counts.alive() + " expired=" + counts.expired()
                    + " expected=" + counts.expected(), actor);
        } catch (BizException alreadyClosed) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("approved", counts.approved());
        payload.put("alive", counts.alive());
        payload.put("expired", counts.expired());
        payload.put("expected", counts.expected());
        payload.put("reason", "INCOMPLETE");
        outboxMapper.insert(UuidV7.generate(), "approval_instance", instanceId, "CONSIGN_ESCALATED",
                json(payload));
    }

    /**
     * NC-01：升级后的唯一恢复入口（{@code /reassign} 为同义别名）。
     * ① ESCALATED → PENDING；② EXPIRED/失联任务重派给现职负责人（保留 original_assignee_id）；
     * ③ repair_count+1。仍在 PENDING 的正常任务不动（他们的票继续有效）。
     */
    @Transactional
    public ApprovalDtos.InstanceView resume(UUID instanceId, String reason) {
        ScopeContext ctx = ScopeContextHolder.require();
        if (reason == null || reason.isBlank()) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "reason", "恢復必須填寫原因");
        }
        ApprovalInstanceRow instance = instances.selectForUpdate(instanceId);
        List<ApprovalInboxRow> rows = taskRepository.byInstance(instanceId);
        boolean allowed = ctx.isAdmin() || (ctx.isDeptHead() && ctx.deptCode() != null
                && rows.stream().anyMatch(r -> ctx.deptCode().equals(r.getDeptCode())));
        if (!allowed) {
            throw new BizException(ErrorCode.SEC_NOT_DEPT_HEAD);
        }
        if (!"ESCALATED".equals(instance.getStatus())) {
            throw new BizException(ErrorCode.BIZ_409_INSTANCE_NOT_ESCALATED);
        }
        try {
            instances.reopen(instanceId);
        } catch (DataIntegrityViolationException e) {
            // R-2：并发下可能已有别人新建的 PENDING 实例，语义是"已有人在推进"
            throw new BizException(ErrorCode.BIZ_409_INSTANCE_ALREADY_OPEN);
        }
        ApprovalNode node = ApprovalNode.byCode(instance.getNodeCode());
        List<ApprovalTaskRow> stale = taskRepository.findExpiredOrOrphan(instanceId);
        for (ApprovalTaskRow task : stale) {
            UUID newAssignee = approvers.resolve(node.role(), task.getDeptCode());
            taskRepository.reassign(task.getId(), newAssignee, task.getAssigneeId(), sla.hoursFor(node),
                    ctx.userId());
        }
        instances.bumpRepairCount(instanceId);
        return view(instanceId);
    }

    /** M-21：SLA 用 DB 扫描（不依赖 Redis 单点）；超时任务置 EXPIRED 后按唯一口径判定升级。 */
    @Transactional
    public int scanOverdue() {
        Set<UUID> affected = new LinkedHashSet<>(taskRepository.expireOverdue());
        for (UUID instanceId : affected) {
            ApprovalInstanceRow instance = instances.findById(instanceId);
            if (instance == null || !"PENDING".equals(instance.getStatus())) {
                continue;
            }
            ApprovalCounts counts = taskRepository.counts(instanceId, instance.getExpectedTaskCount());
            if (counts.needsEscalation()) {
                escalateNow(instanceId, counts, null);
            }
        }
        return affected.size();
    }

    // ---------------- 映射 ----------------

    private ApprovalDtos.InboxItem toInbox(ApprovalInboxRow row, OffsetDateTime now) {
        ApprovalDtos.InboxItem item = new ApprovalDtos.InboxItem();
        item.setId(row.getId());
        item.setInstanceId(row.getInstanceId());
        item.setOrderId(row.getOrderId());
        item.setOrderNo(row.getOrderNo());
        item.setNodeCode(row.getNodeCode());
        item.setDeptCode(row.getDeptCode());
        item.setAssigneeId(row.getAssigneeId());
        item.setOriginalAssigneeId(row.getOriginalAssigneeId());
        item.setStatus(row.getStatus());
        item.setIsProxy(row.getIsProxy());
        item.setProxyReason(row.getProxyReason());
        item.setSlaDueAt(row.getSlaDueAt());
        item.setCreatedAt(row.getCreatedAt());
        item.setMode(row.getMode());
        item.setInstanceStatus(row.getInstanceStatus());
        item.setRoundNo(row.getRoundNo());
        item.setExpectedTaskCount(row.getExpectedTaskCount());
        item.setOverdue(row.getSlaDueAt() != null && row.getSlaDueAt().isBefore(now));
        return item;
    }

    private ApprovalDtos.InstanceView toInstanceView(ApprovalInstanceRow instance, List<ApprovalInboxRow> rows,
                                                     ApprovalCounts counts) {
        ApprovalDtos.InstanceView view = new ApprovalDtos.InstanceView();
        view.setId(instance.getId());
        view.setOrderId(instance.getOrderId());
        view.setOrderNo(rows.isEmpty() ? null : rows.get(0).getOrderNo());
        view.setFlowCode(instance.getFlowCode());
        view.setNodeCode(instance.getNodeCode());
        view.setMode(instance.getMode());
        view.setQuorum(instance.getQuorum());
        view.setStatus(instance.getStatus());
        view.setRoundNo(instance.getRoundNo());
        view.setExpectedTaskCount(instance.getExpectedTaskCount());
        view.setRepairCount(instance.getRepairCount());
        view.setCreatedAt(instance.getSubmittedAt());
        view.setCompletedAt(instance.getCompletedAt());
        view.setRejectReason(instance.getRejectReason());
        view.setApproved(counts.approved());
        view.setAlive(counts.alive());
        view.setExpired(counts.expired());
        view.setTotal(counts.total());
        OffsetDateTime now = OffsetDateTime.now();
        List<ApprovalDtos.TaskView> tasks = new ArrayList<>();
        for (ApprovalInboxRow row : rows) {
            ApprovalDtos.TaskView task = new ApprovalDtos.TaskView();
            task.setId(row.getId());
            task.setNodeCode(row.getNodeCode());
            task.setDeptCode(row.getDeptCode());
            task.setAssigneeId(row.getAssigneeId());
            task.setOriginalAssigneeId(row.getOriginalAssigneeId());
            task.setStatus(row.getStatus());
            task.setDecisionNote(row.getDecisionNote());
            task.setDecidedAt(row.getDecidedAt());
            task.setSlaDueAt(row.getSlaDueAt());
            task.setIsProxy(row.getIsProxy());
            task.setProxyReason(row.getProxyReason());
            task.setOverdue(row.getSlaDueAt() != null && row.getSlaDueAt().isBefore(now)
                    && "PENDING".equals(row.getStatus()));
            tasks.add(task);
        }
        view.setTasks(tasks);
        return view;
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    private UUID opsDeptId(ScopeContext ctx) {
        DepartmentRow ops = departmentRepository.findByCode("OPS");
        return ops == null ? ctx.deptId() : ops.getId();
    }

    private UUID salesDeptId(ScopeContext ctx) {
        DepartmentRow sales = departmentRepository.findByCode("SALES");
        return sales == null ? ctx.deptId() : sales.getId();
    }
}
