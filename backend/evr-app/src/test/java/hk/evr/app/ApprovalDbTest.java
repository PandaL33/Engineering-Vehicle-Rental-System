package hk.evr.app;

import hk.evr.app.api.dto.ApprovalDtos;
import hk.evr.app.api.dto.OrderDtos;
import hk.evr.app.service.ApprovalService;
import hk.evr.app.service.DecideResult;
import hk.evr.app.service.DepartmentTaskService;
import hk.evr.app.service.DispatchService;
import hk.evr.app.service.OrderService;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.UserLevel;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.scope.ScopeType;
import hk.evr.domain.workflow.ApprovalDecision;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M3 验收锚点（真 PG16）：审批引擎、四部门会签、驳回重提、升级恢复与归属校验。
 *
 * <p>全程使用<b>真实部门角色</b>（OPS_HEAD / TOW_HEAD / BLD_HEAD / HOSE_HEAD / WH_HEAD），
 * 覆盖 AC-10/AC-11 与 §12 的 NC-01、NC-03、NB-02、NB-04 用例。
 */
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ApprovalDbTest {

    private static final String ADMIN = "E0001";
    private static final String OPS_HEAD = "E0101";
    private static final String OPS_MEMBER = "E0102";
    private static final String SALES_MEMBER = "E0201";
    private static final String TOW_HEAD = "E0402";
    private static final String BLD_HEAD = "E0501";
    private static final String HOSE_HEAD = "E0601";
    private static final String WH_HEAD = "E0701";

    private static final UUID MGMT_DEPT = UUID.fromString("d0000000-0000-4000-8000-000000000008");
    private static final UUID ADMIN_ID = UUID.fromString("b0000000-0000-4000-8000-000000000001");

    private static final String CUSTOMER = "ac000000-0000-4000-8000-000000000001";
    private static final String SITE_OPEN = "ad000000-0000-4000-8000-000000000002";
    private static final String SITE_STRICT = "ad000000-0000-4000-8000-000000000001";
    private static final String MODEL_46 = "c0000000-0000-4000-8000-000000000046";
    private static final String PUMP_101 = "e0000000-0000-4000-8000-000000000101";
    private static final String PUMP_102 = "e0000000-0000-4000-8000-000000000102";
    private static final String PUMP_105 = "e0000000-0000-4000-8000-000000000105";
    private static final String OP_001 = "f0000000-0000-4000-8000-000000000001";
    private static final String OP_002 = "f0000000-0000-4000-8000-000000000002";
    private static final String OP_004 = "f0000000-0000-4000-8000-000000000004";

    private static final EmbeddedPostgres POSTGRES;

    static {
        try {
            POSTGRES = EmbeddedPostgres.builder().start();
        } catch (IOException e) {
            throw new IllegalStateException("無法啟動嵌入式 PostgreSQL", e);
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
    }

    @Autowired
    private OrderService orderService;
    @Autowired
    private DispatchService dispatchService;
    @Autowired
    private DepartmentTaskService taskService;
    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void adminContext() {
        ScopeContextHolder.set(ScopeContext.builder(ADMIN_ID, MGMT_DEPT, "MGMT", UserLevel.ADMIN)
                .userName("tester").build());
    }

    @AfterEach
    void clearContext() {
        ScopeContextHolder.clear();
    }

    // ---------------- 四部门会签全流程 ----------------

    @Test
    @Order(1)
    void countersignFullFlowClosesInstanceAndMovesOrderToReady() {
        String orderId = newOrder("2027-03-01");
        as(OPS_MEMBER);
        assign(orderId, PUMP_101);

        as(OPS_HEAD);
        dispatchService.approve(UUID.fromString(orderId));
        UUID instance = countersignInstance(UUID.fromString(orderId));
        assertThat(instanceStatus(instance)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT expected_task_count FROM approval_instance WHERE id = ?",
                Integer.class, instance)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_task WHERE instance_id = ?",
                Integer.class, instance)).isEqualTo(4);
        // 执行记录只作载体：每部门一条，并挂到对应审批任务
        assertThat(jdbc.queryForObject("SELECT count(*) FROM department_task WHERE order_id = ? AND round_no = 1"
                + " AND approval_task_id IS NOT NULL", Integer.class, UUID.fromString(orderId))).isEqualTo(4);

        confirmAs(TOW_HEAD, orderId);
        confirmAs(BLD_HEAD, orderId);
        confirmAs(WH_HEAD, orderId);
        assertThat(instanceStatus(instance)).isEqualTo("PENDING");
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("DISPATCHED");

        confirmAs(HOSE_HEAD, orderId);
        assertThat(instanceStatus(instance)).isEqualTo("APPROVED");
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assignment WHERE order_id = ? AND status = 'DEPT_CONFIRMED'",
                Integer.class, UUID.fromString(orderId))).isEqualTo(1);
        ApprovalDtos.InstanceView view = approvalService.view(instance);
        assertThat(view.getApproved()).isEqualTo(4);
        assertThat(view.getTasks()).allMatch(t -> "APPROVED".equals(t.getStatus()));
    }

    @Test
    @Order(2)
    void inboxOnlyShowsOwnPendingTasks() {
        String orderId = newOrder("2027-03-03");
        as(OPS_MEMBER);
        assign(orderId, PUMP_101);
        as(OPS_HEAD);
        dispatchService.approve(UUID.fromString(orderId));
        UUID instance = countersignInstance(UUID.fromString(orderId));
        UUID hoseTask = pendingTask(instance, "HOSE");

        as(HOSE_HEAD);
        List<ApprovalDtos.InboxItem> hoseInbox = approvalService.inbox();
        assertThat(hoseInbox).extracting(ApprovalDtos.InboxItem::getId).containsExactly(hoseTask);

        as(TOW_HEAD);
        assertThat(approvalService.inbox()).extracting(ApprovalDtos.InboxItem::getDeptCode).containsOnly("TOW");
        assertThat(approvalService.inbox().get(0).getRoundNo()).isEqualTo(1);
        assertThat(approvalService.inbox().get(0).getExpectedTaskCount()).isEqualTo(4);
    }

    // ---------------- 驳回 + 两轮重提 ----------------

    @Test
    @Order(3)
    void rejectAndResubmitTwiceBumpsRoundWithoutUniqueViolation() {
        String orderId = newOrder("2027-03-04");
        UUID order = UUID.fromString(orderId);
        as(OPS_MEMBER);
        OrderDtos.AssignmentView first = assign(orderId, PUMP_101);
        as(OPS_HEAD);
        dispatchService.approve(order);

        confirmAs(TOW_HEAD, orderId);
        // 散喉部驳回：审批事实保留 REJECTED，其余未决任务作废，订单回 S5
        as(HOSE_HEAD);
        taskService.reject(departmentTaskId(order, 1, "HOSE"), "駁喉工人手不足");
        as(ADMIN);
        assertThat(orderService.get(order).getStatus()).isEqualTo("ASSIGNED");
        UUID firstInstance = countersignInstance(order);
        assertThat(instanceStatus(firstInstance)).isEqualTo("REJECTED");
        assertThat(jdbc.queryForList("SELECT status FROM approval_task WHERE instance_id = ?", String.class,
                firstInstance)).containsExactlyInAnyOrder("APPROVED", "REJECTED", "VOIDED", "VOIDED");

        // 无实质变更不可原地重提
        as(OPS_MEMBER);
        expectBiz(ErrorCode.BIZ_422_NO_ASSIGNMENT_CHANGE,
                () -> dispatchService.resubmit(order, resubmit("原樣重提")));

        // 第一轮重提：换泵車
        OrderDtos.AssignUpdateRequest change = new OrderDtos.AssignUpdateRequest();
        change.setPumpId(PUMP_105);
        dispatchService.updateAssignment(first.getId(), change);
        OrderDtos.ResubmitResult round2 = dispatchService.resubmit(order, resubmit("改派 P-105"));
        assertThat(round2.getRoundNo()).isEqualTo(2);

        as(OPS_HEAD);
        dispatchService.approve(order);
        assertThat(instanceRound(countersignInstance(order))).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM department_task WHERE order_id = ? AND round_no = 2",
                Integer.class, order)).isEqualTo(4);

        // 第二轮驳回 → 再重提（两轮无 23505）
        as(BLD_HEAD);
        taskService.reject(departmentTaskId(order, 2, "BLD"), "泵管未到位");
        as(ADMIN);
        assertThat(orderService.get(order).getStatus()).isEqualTo("ASSIGNED");
        as(OPS_MEMBER);
        OrderDtos.AssignUpdateRequest second = new OrderDtos.AssignUpdateRequest();
        second.setPumpId(PUMP_102);
        dispatchService.updateAssignment(first.getId(), second);
        OrderDtos.ResubmitResult round3 = dispatchService.resubmit(order, resubmit("再改派 P-102"));
        assertThat(round3.getRoundNo()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT reroute_count FROM rental_order WHERE id = ?", Integer.class, order))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM order_state_transition WHERE order_id = ?"
                + " AND action_code = 'T17a'", Integer.class, order)).isEqualTo(2);
        // 旧轮实例保留供审计
        assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_instance WHERE order_id = ?"
                + " AND node_code = 'AP-3~6'", Integer.class, order)).isEqualTo(2);
    }

    // ---------------- 升级 → 恢复（NC-01 / NC-03） ----------------

    @Test
    @Order(4)
    void expiredTaskEscalatesAndResumeReassignsIt() {
        String orderId = newOrder("2027-03-05");
        UUID order = UUID.fromString(orderId);
        as(OPS_MEMBER);
        assign(orderId, PUMP_101);
        as(OPS_HEAD);
        dispatchService.approve(order);
        UUID instance = countersignInstance(order);

        // 人为制造一条 EXPIRED：alive 3 < expected 4 → 必须升级（NC-03）
        jdbc.update("UPDATE approval_task SET status = 'EXPIRED' WHERE instance_id = ? AND dept_code = 'WH'",
                instance);
        UUID towTask = pendingTask(instance, "TOW");
        as(TOW_HEAD);
        DecideResult result = approvalService.decide(towTask, ApprovalDecision.APPROVED, null, null);
        assertThat(result.needsEscalation()).isTrue();
        assertThat(instanceStatus(instance)).isEqualTo("ESCALATED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE aggregate_id = ?"
                + " AND event_type = 'CONSIGN_ESCALATED'", Integer.class, instance)).isEqualTo(1);
        // 升级后直接审批会被拒绝（必须显式恢复，NC-01）
        as(BLD_HEAD);
        expectBiz(ErrorCode.BIZ_409_INSTANCE_ESCALATED,
                () -> approvalService.decide(pendingTask(instance, "BLD"), ApprovalDecision.APPROVED, null, null));

        // 恢复：实例回 PENDING + EXPIRED 任务重派 + repair_count+1
        as(WH_HEAD);
        ApprovalDtos.InstanceView resumed = approvalService.resume(instance, "負責人已回崗");
        assertThat(resumed.getStatus()).isEqualTo("PENDING");
        assertThat(resumed.getRepairCount()).isEqualTo(1);
        assertThat(pendingTask(instance, "WH")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT original_assignee_id FROM approval_task WHERE instance_id = ?"
                + " AND dept_code = 'WH'", UUID.class, instance)).isNotNull();

        // 恢复后可继续审批直至 READY
        as(BLD_HEAD);
        approvalService.decide(pendingTask(instance, "BLD"), ApprovalDecision.APPROVED, null, null);
        as(HOSE_HEAD);
        approvalService.decide(pendingTask(instance, "HOSE"), ApprovalDecision.APPROVED, null, null);
        as(WH_HEAD);
        DecideResult last = approvalService.decide(pendingTask(instance, "WH"), ApprovalDecision.APPROVED, null, null);
        assertThat(last.status()).isEqualTo("APPROVED");
        assertThat(orderService.get(order).getStatus()).isEqualTo("READY");
    }

    @Test
    @Order(5)
    void slaScanExpiresOverdueTasksAndEscalates() {
        String orderId = newOrder("2027-03-06");
        UUID order = UUID.fromString(orderId);
        as(OPS_MEMBER);
        assign(orderId, PUMP_101);
        as(OPS_HEAD);
        dispatchService.approve(order);
        UUID instance = countersignInstance(order);

        jdbc.update("UPDATE approval_task SET sla_due_at = now() - interval '1 hour' WHERE instance_id = ?",
                instance);
        int affected = approvalService.scanOverdue();
        assertThat(affected).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForList("SELECT status FROM approval_task WHERE instance_id = ?", String.class,
                instance)).containsOnly("EXPIRED");
        assertThat(instanceStatus(instance)).isEqualTo("ESCALATED");
        // IC-4：notified_at 作为扫描条件，重复扫描不会重复升级/重复通知
        assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_task WHERE instance_id = ?"
                + " AND notified_at IS NOT NULL", Integer.class, instance)).isEqualTo(4);
        assertThat(approvalService.scanOverdue()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE aggregate_id = ?"
                + " AND event_type = 'CONSIGN_ESCALATED'", Integer.class, instance)).isEqualTo(1);
    }

    // ---------------- 单审节点与归属校验 ----------------

    @Test
    @Order(6)
    void sequentialNodeClosesOnApproveAndReject() {
        String approved = newOrder("2027-03-07");
        as(OPS_MEMBER);
        assign(approved, PUMP_101);
        UUID ap2 = singleInstance(UUID.fromString(approved), "AP-2");
        assertThat(jdbc.queryForObject("SELECT expected_task_count FROM approval_instance WHERE id = ?",
                Integer.class, ap2)).isEqualTo(1);
        as(OPS_HEAD);
        dispatchService.approve(UUID.fromString(approved));
        assertThat(instanceStatus(ap2)).isEqualTo("APPROVED");

        String rejected = newOrder("2027-03-08");
        as(OPS_MEMBER);
        assign(rejected, PUMP_101);
        UUID rejectedAp2 = singleInstance(UUID.fromString(rejected), "AP-2");
        as(OPS_HEAD);
        dispatchService.reject(UUID.fromString(rejected), "泵車調配衝突");
        assertThat(instanceStatus(rejectedAp2)).isEqualTo("REJECTED");
        assertThat(orderService.get(UUID.fromString(rejected)).getStatus()).isEqualTo("OP_CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_instance WHERE order_id = ?"
                + " AND node_code = 'AP-3~6'", Integer.class, UUID.fromString(rejected))).isZero();
    }

    @Test
    @Order(7)
    void actionGuardRejectsNonAssigneeAndProxyNeedsReason() {
        String orderId = newOrder("2027-03-09");
        UUID order = UUID.fromString(orderId);
        as(OPS_MEMBER);
        assign(orderId, PUMP_101);
        as(OPS_HEAD);
        dispatchService.approve(order);
        UUID instance = countersignInstance(order);
        UUID hoseTask = pendingTask(instance, "HOSE");
        UUID hoseHeadId = userId(HOSE_HEAD);

        // 非归属人（同层级但非本部门）→ 403，且不暴露任务内容
        as(BLD_HEAD);
        expectBiz(ErrorCode.SEC_TASK_NOT_ASSIGNED,
                () -> approvalService.decide(hoseTask, ApprovalDecision.APPROVED, null, null));

        // 代审：仅 ADMIN 且必须填原因
        as(ADMIN);
        expectBiz(ErrorCode.BIZ_422_PROXY_REASON_REQUIRED,
                () -> approvalService.decide(hoseTask, ApprovalDecision.APPROVED, null, null));
        DecideResult proxied = approvalService.decide(hoseTask, ApprovalDecision.APPROVED, "負責人休假定代審", "總經理代審");
        assertThat(proxied.status()).isEqualTo("PENDING");
        Map<String, Object> row = jdbc.queryForMap("SELECT assignee_id, original_assignee_id, is_proxy, proxy_reason"
                + " FROM approval_task WHERE id = ?", hoseTask);
        assertThat(row.get("assignee_id")).isEqualTo(hoseHeadId);
        assertThat(row.get("original_assignee_id")).isEqualTo(hoseHeadId);
        assertThat(row.get("is_proxy")).isEqualTo(true);
        assertThat(row.get("proxy_reason")).isEqualTo("總經理代審");
        // actor_id 恒为真实操作者（审批流水按 ADMIN 记录）
        assertThat(jdbc.queryForObject("SELECT version FROM approval_task WHERE id = ?", Integer.class, hoseTask))
                .isGreaterThanOrEqualTo(1);
    }

    // ---------------- 待办中心走完四部门会签（B-1） ----------------

    @Test
    @Order(8)
    void approvalCenterCountersignKeepsSingleTruth() {
        String orderId = newOrder("2027-03-10", SITE_OPEN, "08:00", "18:00");
        UUID order = UUID.fromString(orderId);
        as(OPS_MEMBER);
        assign(orderId, PUMP_101);
        as(OPS_HEAD);
        dispatchService.approve(order);
        UUID instance = countersignInstance(order);

        // 不走 /department-tasks/:id/confirm，全部从待办中心一键通过
        for (String head : List.of(TOW_HEAD, BLD_HEAD, HOSE_HEAD, WH_HEAD)) {
            as(head);
            UUID taskId = approvalService.inbox().stream()
                    .filter(item -> instance.equals(item.getInstanceId()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("待办中心缺少 " + head + " 的任务"))
                    .getId();
            approvalService.decide(taskId, ApprovalDecision.APPROVED, null, null);
        }

        assertThat(instanceStatus(instance)).isEqualTo("APPROVED");
        assertThat(orderService.get(order).getStatus()).isEqualTo("READY");
        // 单一真相源：审批通过必须同步执行记录，不能留 PENDING 让事后补确认
        assertThat(jdbc.queryForObject("SELECT count(*) FROM department_task WHERE order_id = ?"
                + " AND round_no = 1 AND status = 'CONFIRMED'", Integer.class, order)).isEqualTo(4);
        assertThat(jdbc.queryForList("SELECT action_code FROM order_state_transition WHERE order_id = ?",
                String.class, order)).contains("T12", "T13", "T14", "T15", "T16");

        // 已同步后再次走部门确认入口：明确报"已处理"，不是"已通过却仍 PENDING"
        as(TOW_HEAD);
        expectBiz(ErrorCode.BIZ_409_STATE_CONFLICT,
                () -> taskService.confirm(departmentTaskId(order, 1, "TOW")));
    }

    @Test
    @Order(9)
    void approvalCenterEnforcesHoseAndTowingGuards() {
        String orderId = newOrder("2027-03-11", SITE_STRICT, "08:00", "12:00");
        UUID order = UUID.fromString(orderId);
        as(OPS_MEMBER);
        assign(orderId, PUMP_101);
        as(OPS_HEAD);
        dispatchService.approve(order);
        UUID instance = countersignInstance(order);

        // X-07：ST-01 需 2 名駁喉工、实派 0 → 待办中心通过必须被阻断，审批事实不落库
        as(HOSE_HEAD);
        UUID hoseTask = pendingTask(instance, "HOSE");
        expectBiz(ErrorCode.BIZ_422_X07_HOSE_SHORT,
                () -> approvalService.decide(hoseTask, ApprovalDecision.APPROVED, null, null));
        assertThat(jdbc.queryForObject("SELECT status FROM approval_task WHERE id = ?", String.class, hoseTask))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT status FROM department_task WHERE order_id = ?"
                + " AND dept_code = 'HOSE'", String.class, order)).isEqualTo("PENDING");

        // X-06：拖車時間晚於整單最早開工 → 同一入口同样阻断
        jdbc.update("UPDATE department_task SET planned_at = ? WHERE order_id = ? AND dept_code = 'TOW'",
                OffsetDateTime.parse("2027-03-11T09:00:00+08:00"), order);
        as(TOW_HEAD);
        expectBiz(ErrorCode.BIZ_422_X06_TOW_TIME_CONFLICT,
                () -> approvalService.decide(pendingTask(instance, "TOW"), ApprovalDecision.APPROVED, null, null));

        // 补齐駁喉工后，同一入口可通过并同步执行记录
        as(HOSE_HEAD);
        UUID assignmentId = jdbc.queryForObject("SELECT id FROM assignment WHERE order_id = ?", UUID.class, order);
        dispatchService.addHoseWorker(assignmentId, hoseWorker(OP_002));
        dispatchService.addHoseWorker(assignmentId, hoseWorker(OP_004));
        assertThat(approvalService.decide(hoseTask, ApprovalDecision.APPROVED, null, null).status())
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT status FROM department_task WHERE order_id = ?"
                + " AND dept_code = 'HOSE'", String.class, order)).isEqualTo("CONFIRMED");
    }

    // ---------------- helpers ----------------

    private void as(String employeeNo) {
        Map<String, Object> user = jdbc.queryForMap("SELECT u.id, u.dept_id, d.code AS dept_code, u.level"
                + " FROM app_user u JOIN department d ON d.id = u.dept_id WHERE u.employee_no = ?", employeeNo);
        ScopeContext.Builder builder = ScopeContext.builder((UUID) user.get("id"), (UUID) user.get("dept_id"),
                (String) user.get("dept_code"), UserLevel.valueOf(String.valueOf(user.get("level"))))
                .userName(employeeNo);
        for (Map<String, Object> perm : jdbc.queryForList("SELECT rp.perm_code, rp.scope FROM role_permission rp"
                + " JOIN user_role ur ON ur.role_id = rp.role_id WHERE ur.user_id = ?", user.get("id"))) {
            builder.permission(String.valueOf(perm.get("perm_code")),
                    ScopeType.valueOf(String.valueOf(perm.get("scope"))));
        }
        ScopeContextHolder.set(builder.build());
    }

    private UUID userId(String employeeNo) {
        return jdbc.queryForObject("SELECT id FROM app_user WHERE employee_no = ?", UUID.class, employeeNo);
    }

    private String newOrder(String date) {
        return newOrder(date, SITE_OPEN, "08:00", "18:00");
    }

    private String newOrder(String date, String siteId, String from, String to) {
        OrderDtos.RequirementInput line = new OrderDtos.RequirementInput();
        line.setWorkDate(LocalDate.parse(date));
        line.setTimeFrom(LocalTime.parse(from));
        line.setTimeTo(LocalTime.parse(to));
        line.setPumpModelId(MODEL_46);
        line.setPumpQty(1);
        OrderDtos.CreateRequest req = new OrderDtos.CreateRequest();
        req.setCustomerId(CUSTOMER);
        req.setSiteId(siteId);
        req.setSource("PHONE");
        req.setRequirements(java.util.Collections.singletonList(line));

        as(SALES_MEMBER);
        OrderDtos.OrderView created = orderService.create(req);
        as(OPS_MEMBER);
        orderService.confirmCall(created.getId(), new OrderDtos.ConfirmCallRequest());
        return created.getId().toString();
    }

    private OrderDtos.HoseWorkerCreate hoseWorker(String operatorId) {
        OrderDtos.HoseWorkerCreate req = new OrderDtos.HoseWorkerCreate();
        req.setOperatorId(operatorId);
        return req;
    }

    private OrderDtos.AssignmentView assign(String orderId, String pumpId) {
        OrderDtos.AssignRequest req = new OrderDtos.AssignRequest();
        req.setRequirementId(orderService.get(UUID.fromString(orderId)).getRequirements().get(0).getId().toString());
        req.setPumpId(pumpId);
        req.setOperatorId(OP_001);
        return dispatchService.assign(req);
    }

    private void confirmAs(String employeeNo, String orderId) {
        as(employeeNo);
        int roundNo = jdbc.queryForObject("SELECT max(round_no) FROM department_task WHERE order_id = ?",
                Integer.class, UUID.fromString(orderId));
        UUID taskId = departmentTaskId(UUID.fromString(orderId), roundNo,
                deptCodeOf(employeeNo));
        taskService.confirm(taskId);
    }

    private String deptCodeOf(String employeeNo) {
        return jdbc.queryForObject("SELECT d.code FROM app_user u JOIN department d ON d.id = u.dept_id"
                + " WHERE u.employee_no = ?", String.class, employeeNo);
    }

    private UUID departmentTaskId(UUID orderId, int roundNo, String deptCode) {
        return jdbc.queryForObject("SELECT id FROM department_task WHERE order_id = ? AND round_no = ?"
                + " AND dept_code = ?", UUID.class, orderId, roundNo, deptCode);
    }

    private UUID countersignInstance(UUID orderId) {
        return jdbc.queryForObject("SELECT id FROM approval_instance WHERE order_id = ? AND node_code = 'AP-3~6'"
                + " ORDER BY round_no DESC, submitted_at DESC LIMIT 1", UUID.class, orderId);
    }

    private UUID singleInstance(UUID orderId, String nodeCode) {
        return jdbc.queryForObject("SELECT id FROM approval_instance WHERE order_id = ? AND node_code = ?"
                + " ORDER BY round_no DESC, submitted_at DESC LIMIT 1", UUID.class, orderId, nodeCode);
    }

    private String instanceStatus(UUID instanceId) {
        return jdbc.queryForObject("SELECT status FROM approval_instance WHERE id = ?", String.class, instanceId);
    }

    private int instanceRound(UUID instanceId) {
        return jdbc.queryForObject("SELECT round_no FROM approval_instance WHERE id = ?", Integer.class, instanceId);
    }

    private UUID pendingTask(UUID instanceId, String deptCode) {
        return jdbc.queryForObject("SELECT id FROM approval_task WHERE instance_id = ? AND dept_code = ?"
                + " AND status = 'PENDING'", UUID.class, instanceId, deptCode);
    }

    private OrderDtos.ResubmitRequest resubmit(String summary) {
        OrderDtos.ResubmitRequest req = new OrderDtos.ResubmitRequest();
        req.setSummary(summary);
        return req;
    }

    /** MyBatis 会把 SQL 执行期抛出的 BizException 包成 PersistenceException，这里统一解包断言。 */
    private void expectBiz(ErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).satisfies(e -> {
            Throwable cause = e;
            while (cause != null && !(cause instanceof BizException)) {
                cause = cause.getCause();
            }
            assertThat(cause).as("期望業務異常 %s", code).isInstanceOf(BizException.class);
            assertThat(((BizException) cause).errorCode()).isEqualTo(code);
        });
    }
}
