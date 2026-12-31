package hk.evr.app.service;

import hk.evr.app.config.ApprovalSlaProperties;
import hk.evr.common.util.UuidV7;
import hk.evr.domain.workflow.ApprovalNode;
import hk.evr.infra.db.entity.ApprovalInstanceRow;
import hk.evr.infra.db.entity.ApprovalTaskRow;
import hk.evr.infra.repository.ApprovalInstanceRepository;
import hk.evr.infra.repository.ApprovalTaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 审批引擎（§6.2 / NC-04）。
 *
 * <p>两类入口分开：{@link #openCountersign} 应有票数＝部门数，{@link #openSequential}
 * 恒为 1 并按 role 解析审批人（v1.3 的通用 open() 写死 AP-3~6 导致单审节点永不关闭）。
 * 两者都走 {@link #open}，其中 {@code expectedTaskCount} 与实建任务数同源（R-6 构造期断言）。
 */
@Service
public class ApprovalEngine {

    public static final String FLOW_ORDER_DISPATCH = "ORDER_DISPATCH";
    public static final String OBJECT_ORDER = "ORDER";
    public static final String OBJECT_WORKSHEET = "WORKSHEET";
    public static final String OBJECT_QUOTATION = "QUOTATION";
    public static final String OBJECT_FIN_SO = "FINANCE_SALES_ORDER";
    public static final String OBJECT_INVOICE = "INVOICE";
    public static final String FLOW_WORKSHEET = "WORKSHEET_APPROVAL";
    public static final String FLOW_QUOTATION = "QUOTATION_APPROVAL";
    public static final String FLOW_FIN_SO = "FIN_SO_APPROVAL";
    public static final String FLOW_INVOICE = "INVOICE_APPROVAL";

    private final ApprovalInstanceRepository instances;
    private final ApprovalTaskRepository tasks;
    private final ApproverResolver approvers;
    private final ApprovalSlaProperties sla;

    public ApprovalEngine(ApprovalInstanceRepository instances, ApprovalTaskRepository tasks,
                          ApproverResolver approvers, ApprovalSlaProperties sla) {
        this.instances = instances;
        this.tasks = tasks;
        this.approvers = approvers;
        this.sla = sla;
    }

    /**
     * 会签入口：一部门一条 approval_task；department_task 只是执行记录，不参与计数（NI-12）。
     *
     * <p>{@code roundNo} 必须沿用本轮派工轮次（AP-2 的轮次）：轮次只在 T17a 重提时递增，
     * 不能按节点各算一轮，否则执行记录查询与会签进度会错位。
     */
    @Transactional
    public ApprovalInstanceRow openCountersign(ApprovalNode node, UUID orderId, Long revisionSum,
                                               String changeSummary, UUID actor, int roundNo) {
        List<PlannedTask> plan = new ArrayList<>();
        for (String deptCode : node.deptCodes()) {
            plan.add(new PlannedTask(deptCode, approvers.resolve(node.role(), deptCode)));
        }
        return open(node, OBJECT_ORDER, orderId, orderId, FLOW_ORDER_DISPATCH, roundNo, revisionSum,
                changeSummary, actor, plan);
    }

    /** 单审入口（AP-2 等）：审批人按 node 的 role 解析，depts 不参与建任务。 */
    @Transactional
    public ApprovalInstanceRow openSequential(ApprovalNode node, UUID orderId, Long revisionSum,
                                              String changeSummary, UUID actor) {
        String deptCode = node.deptCodes().get(0);
        List<PlannedTask> plan = List.of(new PlannedTask(deptCode, approvers.resolve(node.role(), deptCode)));
        return open(node, OBJECT_ORDER, orderId, orderId, FLOW_ORDER_DISPATCH,
                instances.maxRoundByOrder(orderId) + 1, revisionSum, changeSummary, actor, plan);
    }

    /**
     * 单据单审入口（AP-7～AP-10）：审批对象不是订单本身，round 按「对象 + 节点」取最大值 +1，
     * 保证重提递增、旧实例保留供审计（M-10）。
     */
    @Transactional
    public ApprovalInstanceRow openSequentialFor(ApprovalNode node, String objectType, UUID objectId,
                                                 UUID orderId, String flowCode, Long revisionSum,
                                                 String changeSummary, UUID actor) {
        String deptCode = node.deptCodes().get(0);
        List<PlannedTask> plan = List.of(new PlannedTask(deptCode, approvers.resolve(node.role(), deptCode)));
        int round = instances.maxRoundByObject(objectType, objectId, node.code()) + 1;
        return open(node, objectType, objectId, orderId, flowCode, round, revisionSum, changeSummary, actor,
                plan);
    }

    public ApprovalInstanceRow requireInFlight(String objectType, UUID objectId, String flowCode,
                                               String nodeCode) {
        return instances.requireInFlight(objectType, objectId, flowCode, nodeCode);
    }

    public ApprovalInstanceRow findInFlight(String objectType, UUID objectId, String flowCode, String nodeCode) {
        return instances.findInFlight(objectType, objectId, flowCode, nodeCode);
    }

    public ApprovalInstanceRow requireInFlight(ApprovalNode node, UUID orderId) {
        return instances.requireInFlight(OBJECT_ORDER, orderId, FLOW_ORDER_DISPATCH, node.code());
    }

    public ApprovalInstanceRow findInFlight(ApprovalNode node, UUID orderId) {
        return instances.findInFlight(OBJECT_ORDER, orderId, FLOW_ORDER_DISPATCH, node.code());
    }

    private ApprovalInstanceRow open(ApprovalNode node, String objectType, UUID objectId, UUID orderId,
                                     String flowCode, int roundNo, Long revisionSum,
                                     String changeSummary, UUID actor, List<PlannedTask> plan) {
        if (plan.size() != node.expectedTaskCount()) {
            // R-6：应有票数与实建任务数必须同源，否则会签永远凑不满或提前关闭
            throw new IllegalStateException("expectedTaskCount 与实建任务数不一致: "
                    + node.expectedTaskCount() + " vs " + plan.size());
        }
        ApprovalInstanceRow instance = new ApprovalInstanceRow();
        instance.setId(UuidV7.generate());
        instance.setOrderId(orderId);
        instance.setObjectType(objectType);
        instance.setObjectId(objectId);
        instance.setFlowCode(flowCode);
        instance.setFlowVersion(1);
        instance.setNodeCode(node.code());
        instance.setMode(node.mode().name());
        instance.setQuorum(node.quorum().name());
        instance.setExpectedTaskCount(node.expectedTaskCount());
        instance.setRoundNo(roundNo);
        instance.setStatus("PENDING");
        instance.setRepairCount(0);
        instance.setRevisionSum(revisionSum);
        instance.setSubmittedBy(actor);
        instance.setChangeSummary(changeSummary);

        ApprovalInstanceRow opened = instances.open(instance);
        if (!opened.getId().equals(instance.getId())) {
            // M-10 幂等命中：已有在途实例，任务已存在，直接返回（不重复建任务）
            return opened;
        }
        OffsetDateTime now = OffsetDateTime.now();
        for (PlannedTask item : plan) {
            ApprovalTaskRow task = new ApprovalTaskRow();
            task.setId(UuidV7.generate());
            task.setInstanceId(instance.getId());
            task.setNodeCode(node.code());
            task.setDeptCode(item.deptCode);
            task.setAssigneeId(item.assigneeId);
            task.setOriginalAssigneeId(item.assigneeId);
            task.setSlaDueAt(now.plusHours(sla.hoursFor(node)));
            task.setCreatedBy(actor);
            task.setUpdatedBy(actor);
            tasks.create(task);
        }
        return instance;
    }

    private static final class PlannedTask {
        private final String deptCode;
        private final UUID assigneeId;

        private PlannedTask(String deptCode, UUID assigneeId) {
            this.deptCode = deptCode;
            this.assigneeId = assigneeId;
        }
    }
}
