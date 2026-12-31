package hk.evr.app;

import hk.evr.app.api.dto.MasterDataDtos;
import hk.evr.app.api.dto.OrderDtos;
import hk.evr.app.config.StartupGuard;
import hk.evr.app.service.DepartmentTaskService;
import hk.evr.app.service.DispatchService;
import hk.evr.app.service.OrderService;
import hk.evr.app.service.PumpService;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.UserLevel;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.scope.ScopeType;
import hk.evr.infra.db.entity.OperatorRow;
import hk.evr.infra.repository.DepartmentTaskRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.OperatorRepository;
import hk.evr.infra.repository.OrderRepository;
import hk.evr.infra.repository.PumpRepository;
import hk.evr.infra.repository.ShortageRepository;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M2 验收锚点（真 PG16）：硬约束、时段冲突、状态流转 T09/T10/T11/T17/T17a、四部门会签、重启复核。
 *
 * <p>权限上下文一律用<b>真实部门角色</b>（从 {@code app_user} + {@code role_permission} 载入），
 * 覆盖销售录单、Operation 派工/审核、四部门会签与跨部门越权，不再只用 ADMIN 跑通流程。
 *
 * <p>基线数据来自 {@code V4__seed_m2.sql}：ST-01 啟德天璽（指定 PM-46、要求驗機、占地 12×5、底盘 3.2）、
 * ST-02 荃灣工地（无限制）；P-101/P-102/P-105 为 PM-46，P-103 维修锁定，P-104 为 PM-36；
 * OP-001 BIG 有效、OP-002 SMALL、OP-003 证件过期、OP-004 在 ST-01 黑名单。
 */
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DispatchDbTest {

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
    private static final String SITE_STRICT = "ad000000-0000-4000-8000-000000000001";
    private static final String SITE_OPEN = "ad000000-0000-4000-8000-000000000002";
    private static final String MODEL_46 = "c0000000-0000-4000-8000-000000000046";
    private static final String MODEL_36 = "c0000000-0000-4000-8000-000000000036";
    private static final String PUMP_101 = "e0000000-0000-4000-8000-000000000101";
    private static final String PUMP_102 = "e0000000-0000-4000-8000-000000000102";
    private static final String PUMP_103 = "e0000000-0000-4000-8000-000000000103";
    private static final String PUMP_104 = "e0000000-0000-4000-8000-000000000104";
    private static final String PUMP_105 = "e0000000-0000-4000-8000-000000000105";
    private static final String OP_001 = "f0000000-0000-4000-8000-000000000001";
    private static final String OP_002 = "f0000000-0000-4000-8000-000000000002";
    private static final String OP_003 = "f0000000-0000-4000-8000-000000000003";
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
    private OrderRepository orderRepository;
    @Autowired
    private DispatchRepository dispatchRepository;
    @Autowired
    private DepartmentTaskRepository departmentTaskRepository;
    @Autowired
    private OperatorRepository operatorRepository;
    @Autowired
    private PumpRepository pumpRepository;
    @Autowired
    private PumpService pumpService;
    @Autowired
    private ShortageRepository shortageRepository;
    @Autowired
    private StartupGuard startupGuard;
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

    // ---------------- 硬约束 ----------------

    @Test
    @Order(1)
    void hardConstraintsBlockIllegalAssignments() {
        as(OPS_MEMBER);
        // H-01 小機手不可開大機
        String h01 = newOrder("2027-02-01", SITE_OPEN, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_H01_LEVEL_MISMATCH, () -> assign(h01, PUMP_101, OP_002, null));

        // V-01 維修鎖定
        String v01 = newOrder("2027-02-01", SITE_OPEN, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_V01_PUMP_UNAVAILABLE, () -> assign(v01, PUMP_103, OP_001, null));

        // V-03 地盤指定型號不符
        String v03 = newOrder("2027-02-01", SITE_STRICT, MODEL_36, 1);
        expectBiz(ErrorCode.BIZ_422_V03_MODEL_MISMATCH, () -> assign(v03, PUMP_104, OP_001, null));

        // V-05 底盤超高（P-105 3.5 > ST-01 3.2）
        String v05 = newOrder("2027-02-01", SITE_STRICT, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_V05_CHASSIS_EXCEEDED, () -> assign(v05, PUMP_105, OP_001, null));

        // V-06 驗機過期（P-102 2026-12-01）
        String v06 = newOrder("2027-02-01", SITE_STRICT, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_V06_INSPECTION_EXPIRED, () -> assign(v06, PUMP_102, OP_001, null));

        // H-03 證件過期（ST-01 要求驗機）
        String h03 = newOrder("2027-02-01", SITE_STRICT, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_H03_LICENSE_EXPIRED, () -> assign(h03, PUMP_101, OP_003, null));

        // H-02 黑名單（未覆蓋）
        String h02 = newOrder("2027-02-01", SITE_STRICT, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_H02_BLACKLIST, () -> assign(h02, PUMP_101, OP_004, null));

        // H-05 機手休假
        String h05 = newOrder("2027-02-01", SITE_OPEN, MODEL_46, 1);
        OperatorRow op = operatorRepository.get(UUID.fromString(OP_001));
        op.setStatus("LEAVE");
        operatorRepository.update(op, ADMIN_ID);
        try {
            expectBiz(ErrorCode.BIZ_422_H05_OPERATOR_UNAVAILABLE, () -> assign(h05, PUMP_101, OP_001, null));
        } finally {
            OperatorRow restore = operatorRepository.get(UUID.fromString(OP_001));
            restore.setStatus("AVAILABLE");
            operatorRepository.update(restore, ADMIN_ID);
        }
    }

    @Test
    @Order(2)
    void narrowSiteRejectsOversizedPump() {
        UUID narrowSite = UUID.randomUUID();
        UUID salesDept = UUID.fromString(deptId("SALES"));
        jdbc.update("INSERT INTO site (id, site_no, name, customer_id, requires_inspection, max_footprint_l,"
                        + " max_footprint_w, max_chassis_height, default_hose_workers, dept_id)"
                        + " VALUES (?, 'ST-NARROW', '窄巷工地', ?, false, 5.0, 3.0, 3.2, 0, ?)",
                narrowSite, UUID.fromString(CUSTOMER), salesDept);
        as(OPS_MEMBER);
        String order = newOrder("2027-02-02", narrowSite.toString(), MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_V04_FOOTPRINT_EXCEEDED, () -> assign(order, PUMP_101, OP_001, null));
    }

    @Test
    @Order(3)
    void blacklistOverrideNeedsHeadAndReason() {
        as(OPS_MEMBER);
        String order = newOrder("2027-02-03", SITE_STRICT, MODEL_46, 1);
        // 成员即便填原因也不能覆盖黑名单
        expectBiz(ErrorCode.BIZ_422_H02_BLACKLIST, () -> assign(order, PUMP_101, OP_004, "客戶書面同意"));

        as(OPS_HEAD);
        OrderDtos.AssignmentView view = assign(order, PUMP_101, OP_004, "客戶書面同意");
        assertThat(view.getOverrideFlags()).contains("H-02");
        assertThat(view.getOverrideReason()).isEqualTo("客戶書面同意");
    }

    // ---------------- 缓冲由服务端计算（M-04） ----------------

    @Test
    @Order(4)
    void clientSuppliedBufferIsRejected() {
        as(OPS_MEMBER);
        String order = newOrder("2027-02-15", SITE_OPEN, MODEL_46, 1);
        OrderDtos.OrderView view = orderService.get(UUID.fromString(order));

        OrderDtos.AssignRequest negative = request(view, PUMP_101, OP_001, null);
        negative.setBufferBeforeMin(-30);
        expectBiz(ErrorCode.BIZ_422_VALIDATION, () -> dispatchService.assign(negative));

        OrderDtos.AssignRequest supplied = request(view, PUMP_101, OP_001, null);
        supplied.setBufferBeforeMin(0);
        supplied.setBufferAfterMin(0);
        expectBiz(ErrorCode.BIZ_422_CLIENT_BUFFER_FORBIDDEN, () -> dispatchService.assign(supplied));

        OrderDtos.AssignmentView ok = dispatchService.assign(request(view, PUMP_101, OP_001, null));
        assertThat(ok.getBufferBeforeMin()).isEqualTo(30);
        assertThat(ok.getBufferAfterMin()).isEqualTo(30);
    }

    // ---------------- 时段冲突 ----------------

    @Test
    @Order(5)
    void slotGapUsesSingleMaxBufferNotSum() {
        as(OPS_MEMBER);
        String first = newOrder("2027-02-04", SITE_OPEN, MODEL_46, 1, "09:00", "12:00");
        OrderDtos.AssignmentView assigned = assign(first, PUMP_101, OP_001, null);
        assertThat(assigned.getStatus()).isEqualTo("PENDING_REVIEW");

        // T09：全部需求行派满 → 订单进入 ASSIGNED
        assertThat(orderService.get(UUID.fromString(first)).getStatus()).isEqualTo("ASSIGNED");

        String overlapping = newOrder("2027-02-04", SITE_OPEN, MODEL_46, 1, "10:00", "13:00");
        expectBiz(ErrorCode.BIZ_409_SLOT_CONFLICT, () -> assign(overlapping, PUMP_101, OP_001, null));

        // 12:15 起：间隔 15 < max(前車 after 30, 本車 before 30) → 缓冲不足
        String tight = newOrder("2027-02-04", SITE_OPEN, MODEL_46, 1, "12:15", "15:15");
        expectBiz(ErrorCode.BIZ_409_SLOT_CONFLICT, () -> assign(tight, PUMP_101, OP_001, null));

        // 12:30 起：间隔 30 = max(30, 30)；若前后相加（需 60）会被误拒（M-04 单向取大）
        String adjacent = newOrder("2027-02-04", SITE_OPEN, MODEL_46, 1, "12:30", "15:30");
        OrderDtos.AssignmentView ok = assign(adjacent, PUMP_101, OP_001, null);
        assertThat(ok.getStatus()).isEqualTo("PENDING_REVIEW");
        assertThat(ok.getBufferBeforeMin()).isEqualTo(30);
        assertThat(ok.getBufferAfterMin()).isEqualTo(30);
    }

    // ---------------- 真实部门角色：订单详情 / 越权 ----------------

    @Test
    @Order(6)
    void orderDetailFollowsDepartmentScopes() {
        as(OPS_MEMBER);
        String orderId = newOrder("2027-02-05", SITE_OPEN, MODEL_46, 1, "08:00", "12:00");
        UUID id = UUID.fromString(orderId);

        // 销售：本人部门订单可见
        as(SALES_MEMBER);
        assertThat(orderService.get(id).getRequirements()).hasSize(1);

        // 销售无派工权限：越权派工被拒（无 pump:read / dispatch:assign）
        expectBiz(ErrorCode.SEC_NO_PERMISSION, () -> assign(orderId, PUMP_101, OP_001, null));

        // 派工未下发（ASSIGNED）时，下游部门看不到订单（DEPT_DOWNSTREAM 仅 DISPATCHED 起）
        as(OPS_MEMBER);
        assign(orderId, PUMP_101, OP_001, null);
        as(TOW_HEAD);
        expectBiz(ErrorCode.SEC_SCOPE_DENIED, () -> orderService.get(id));

        // 下发后拖车部可见
        as(OPS_HEAD);
        dispatchService.approve(id);
        as(TOW_HEAD);
        assertThat(orderService.get(id).getStatus()).isEqualTo("DISPATCHED");
        // 但只能看到本部门任务
        assertThat(taskService.byOrder(id)).extracting(OrderDtos.TaskView::getDeptCode).containsOnly("TOW");
    }

    // ---------------- T10 / T11 ----------------

    @Test
    @Order(7)
    void rejectReleasesBookingsAndApproveGeneratesFourTasks() {
        as(OPS_MEMBER);
        String orderId = newOrder("2027-02-06", SITE_OPEN, MODEL_46, 1, "08:00", "12:00");
        OrderDtos.AssignmentView view = assign(orderId, PUMP_101, OP_001, null);

        as(OPS_HEAD);
        dispatchService.reject(UUID.fromString(orderId), "泵車調配衝突");
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("OP_CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM resource_booking WHERE source_type = 'ASSIGNMENT'"
                + " AND source_id = ? AND status <> 'RELEASED'", Integer.class, view.getId())).isZero();

        as(OPS_MEMBER);
        OrderDtos.AssignmentView again = assign(orderId, PUMP_101, OP_001, null);
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("ASSIGNED");

        as(OPS_HEAD);
        List<OrderDtos.AssignmentView> approved = dispatchService.approve(UUID.fromString(orderId));
        assertThat(approved).hasSize(1);
        assertThat(approved.get(0).getId()).isEqualTo(again.getId());
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("DISPATCHED");

        List<OrderDtos.TaskView> tasks = taskService.byOrder(UUID.fromString(orderId));
        assertThat(tasks).hasSize(4);
        assertThat(tasks).extracting(OrderDtos.TaskView::getDeptCode)
                .containsExactlyInAnyOrder("TOW", "BLD", "HOSE", "WH");
        assertThat(tasks).allMatch(t -> "PENDING".equals(t.getStatus()));
    }

    // ---------------- 四部门会签（真实部门负责人） ----------------

    @Test
    @Order(8)
    void departmentSignOffMovesOrderToReady() {
        as(OPS_MEMBER);
        String orderId = newOrder("2027-02-07", SITE_OPEN, MODEL_36, 1, "08:00", "12:00");
        // P-104 为 PM-36（SMALL），需用小機手；ST-02 不要求驗機
        assign(orderId, PUMP_104, OP_002, null);
        as(OPS_HEAD);
        dispatchService.approve(UUID.fromString(orderId));

        confirmAs(TOW_HEAD, orderId);
        confirmAs(BLD_HEAD, orderId);
        confirmAs(WH_HEAD, orderId);
        as(WH_HEAD);
        // 仅三个部门确认时不流转（会签计数必须跨部门全量统计，不能被 owner_dept_id 收窄）
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("DISPATCHED");

        confirmAs(HOSE_HEAD, orderId);
        as(WH_HEAD);
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("READY");
        // 修订号：每个部门确认都留下 T12–T16 审计流水
        assertThat(jdbc.queryForList("SELECT action_code FROM order_state_transition WHERE order_id = ?",
                String.class, UUID.fromString(orderId)))
                .contains("T12", "T13", "T14", "T15", "T16");
    }

    @Test
    @Order(9)
    void departmentChecksEnforceTowingTimeAndHoseCount() {
        as(OPS_MEMBER);
        String orderId = newOrder("2027-02-08", SITE_STRICT, MODEL_46, 1, "08:00", "12:00");
        assign(orderId, PUMP_101, OP_001, null);
        as(OPS_HEAD);
        dispatchService.approve(UUID.fromString(orderId));

        // X-07：ST-01 默认需 2 名駁喉工，实派 0 → 拒绝确认 HOSE
        as(HOSE_HEAD);
        OrderDtos.TaskView hose = taskOf(orderId, "HOSE");
        expectBiz(ErrorCode.BIZ_422_X07_HOSE_SHORT, () -> taskService.confirm(hose.getId()));

        // X-06：拖車時間晚於作業開始
        as(TOW_HEAD);
        OrderDtos.TaskView towing = taskOf(orderId, "TOW");
        OrderDtos.TaskUpdateRequest update = new OrderDtos.TaskUpdateRequest();
        update.setPlannedAt(OffsetDateTime.parse("2027-02-08T09:00:00+08:00"));
        update.setVersion(towing.getVersion());
        taskService.update(towing.getId(), update);
        expectBiz(ErrorCode.BIZ_422_X06_TOW_TIME_CONFLICT, () -> taskService.confirm(towing.getId()));

        // 散喉部（无 dispatch:read）实派駁喉工：可见性按订单校验
        as(HOSE_HEAD);
        String assignmentId = jdbc.queryForObject("SELECT id::text FROM assignment WHERE order_id = ?",
                String.class, UUID.fromString(orderId));
        dispatchService.addHoseWorker(UUID.fromString(assignmentId), hoseWorker(OP_002));
        dispatchService.addHoseWorker(UUID.fromString(assignmentId), hoseWorker(OP_004));
        assertThat(taskService.confirm(hose.getId()).getStatus()).isEqualTo("CONFIRMED");
    }

    @Test
    @Order(10)
    void departmentRejectVoidsAllTasksAndBlocksCrossDeptConfirm() {
        as(OPS_MEMBER);
        String orderId = newOrder("2027-02-09", SITE_OPEN, MODEL_46, 1, "08:00", "12:00");
        assign(orderId, PUMP_101, OP_001, null);
        as(OPS_HEAD);
        dispatchService.approve(UUID.fromString(orderId));

        // 拖车部先确认，随后散喉部驳回：其余任务（含已确认）全部作废
        confirmAs(TOW_HEAD, orderId);
        as(ADMIN);
        UUID hoseTaskId = taskOf(orderId, "HOSE").getId();
        as(BLD_HEAD);
        // 大楼部看不到也确认不了散喉部任务（越权 403）
        expectBiz(ErrorCode.SEC_SCOPE_DENIED, () -> taskService.confirm(hoseTaskId));

        as(HOSE_HEAD);
        taskService.reject(hoseTaskId, "駁喉工人手不足");
        as(ADMIN);
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("ASSIGNED");
        assertThat(jdbc.queryForList("SELECT status FROM department_task WHERE order_id = ? AND round_no = 1",
                String.class, UUID.fromString(orderId)))
                .containsOnly("REJECTED", "VOIDED");
        assertThat(jdbc.queryForObject("SELECT status FROM approval_instance WHERE order_id = ?"
                + " AND node_code = 'AP-3~6'", String.class, UUID.fromString(orderId))).isEqualTo("REJECTED");
        // 审批事实：已批准的保留（APPROVED）、驳回的留证、其余未决任务作废（NB-04）
        assertThat(jdbc.queryForList("SELECT status FROM approval_task WHERE instance_id ="
                + " (SELECT id FROM approval_instance WHERE order_id = ? AND node_code = 'AP-3~6')",
                String.class, UUID.fromString(orderId)))
                .containsExactlyInAnyOrder("APPROVED", "REJECTED", "VOIDED", "VOIDED");
    }

    // ---------------- T17a 重提 ----------------

    @Test
    @Order(11)
    void resubmitRequiresRealChangesAndBumpsRound() {
        as(OPS_MEMBER);
        String orderId = newOrder("2027-02-10", SITE_OPEN, MODEL_46, 1, "08:00", "12:00");
        UUID id = UUID.fromString(orderId);
        OrderDtos.AssignmentView first = assign(orderId, PUMP_101, OP_001, null);
        as(OPS_HEAD);
        dispatchService.approve(id);

        as(HOSE_HEAD);
        taskService.reject(taskOf(orderId, "HOSE").getId(), "需換車");
        as(OPS_MEMBER);

        // 无实质变更 → 拒绝原地重提
        expectBiz(ErrorCode.BIZ_422_NO_ASSIGNMENT_CHANGE,
                () -> dispatchService.resubmit(id, resubmit("調整泵車")));

        // 换泵車（实质变更）→ 允许重提，轮次与 reroute_count 各 +1
        OrderDtos.AssignUpdateRequest change = new OrderDtos.AssignUpdateRequest();
        change.setPumpId(PUMP_105);
        dispatchService.updateAssignment(first.getId(), change);

        OrderDtos.ResubmitResult result = dispatchService.resubmit(id, resubmit("改派 P-105"));
        assertThat(result.getStatus()).isEqualTo("ASSIGNED");
        assertThat(result.getRoundNo()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT reroute_count FROM rental_order WHERE id = ?", Integer.class, id))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT max(round_no) FROM approval_instance WHERE order_id = ?",
                Integer.class, id)).isEqualTo(2);

        // 新一轮会签：T10 之后任务按 round_no=2 重建
        as(OPS_HEAD);
        dispatchService.approve(id);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM department_task WHERE order_id = ? AND round_no = 2",
                Integer.class, id)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM order_state_transition"
                + " WHERE order_id = ? AND action_code = 'T17a'", Integer.class, id)).isEqualTo(1);
    }

    // ---------------- 并发 ----------------

    @Test
    @Order(12)
    void concurrentAssignOnSameSlotYieldsOneConflict() throws Exception {
        as(OPS_MEMBER);
        String first = newOrder("2027-02-11", SITE_OPEN, MODEL_46, 1, "08:00", "12:00");
        String second = newOrder("2027-02-11", SITE_OPEN, MODEL_46, 1, "08:00", "12:00");

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (String orderId : new String[]{first, second}) {
                Callable<String> task = () -> {
                    as(OPS_MEMBER);
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                        assign(orderId, PUMP_101, OP_001, null);
                        return "OK";
                    } catch (BizException e) {
                        return e.errorCode().code();
                    } finally {
                        ScopeContextHolder.clear();
                    }
                };
                futures.add(pool.submit(task));
            }
            List<String> results = new ArrayList<>();
            for (Future<String> f : futures) {
                results.add(f.get(60, TimeUnit.SECONDS));
            }
            assertThat(results).containsExactlyInAnyOrder("OK", ErrorCode.BIZ_409_SLOT_CONFLICT.code());
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------------- 缺口与重启复核 ----------------

    @Test
    @Order(13)
    void shortageAlertIsPersistedHealsAndRestartGuardsStillPass() {
        as(OPS_MEMBER);
        // 需求 6 台 PM-46，可用 3 台（P-101/P-102/P-105 未停用）→ gap > 0
        String orderId = newOrder("2027-02-12", SITE_OPEN, MODEL_46, 6);
        assertThat(orderService.get(UUID.fromString(orderId)).getRequirements()).hasSize(1);
        assertThat(shortageRepository.pending(LocalDate.of(2027, 2, 12)))
                .as("缺口应落库（需求 6 台，可用 3 台）")
                .anyMatch(a -> a.getGap() > 0 && a.getWorkDate().equals(LocalDate.of(2027, 2, 12)));

        // 取消订单后缺口自愈（当日不再有该型号告警）
        OrderDtos.CancelRequest cancel = new OrderDtos.CancelRequest();
        cancel.setReason("客戶取消");
        as(OPS_HEAD);
        orderService.cancel(UUID.fromString(orderId), cancel);
        assertThat(shortageRepository.pending(LocalDate.of(2027, 2, 12))).isEmpty();

        int assignments = jdbc.queryForObject("SELECT count(*) FROM assignment", Integer.class);
        // 重启复核：与应用启动同一入口（StartupGuard 内含 SchemaGuard + scope 列校验）重跑
        startupGuard.afterPropertiesSet();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assignment", Integer.class)).isEqualTo(assignments);

        // 排他约束仍在生效（触发器 + EXCLUDE 未被迁移破坏），且触发器已补 M-07 资源一致性校验
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_constraint WHERE conname = 'ex_booking_no_overlap'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_trigger WHERE tgname = 'trg_assignment_booking_guard'",
                Integer.class)).isEqualTo(1);
        String guard = jdbc.queryForObject(
                "SELECT prosrc FROM pg_proc WHERE proname = 'trg_assignment_booking_guard'", String.class);
        assertThat(guard).contains("source_type", "occupied", "NEW.pump_id", "NEW.operator_id");
    }

    @Test
    @Order(15)
    void concurrentAssignDifferentPumpsOnSameRequirementKeepsSeqUnique() throws Exception {
        as(OPS_MEMBER);
        String orderId = newOrder("2027-02-16", SITE_OPEN, MODEL_46, 2, "08:00", "12:00");
        OrderDtos.OrderView view = orderService.get(UUID.fromString(orderId));
        String requirementId = view.getRequirements().get(0).getId().toString();

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<String>> futures = new ArrayList<>();
            String[][] resources = {{PUMP_101, OP_001}, {PUMP_102, OP_003}};
            for (String[] resource : resources) {
                Callable<String> task = () -> {
                    as(OPS_MEMBER);
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                        OrderDtos.AssignRequest req = new OrderDtos.AssignRequest();
                        req.setRequirementId(requirementId);
                        req.setPumpId(resource[0]);
                        req.setOperatorId(resource[1]);
                        dispatchService.assign(req);
                        return "OK";
                    } catch (BizException e) {
                        return e.errorCode().code();
                    } finally {
                        ScopeContextHolder.clear();
                    }
                };
                futures.add(pool.submit(task));
            }
            for (Future<String> f : futures) {
                assertThat(f.get(60, TimeUnit.SECONDS)).isEqualTo("OK");
            }
        } finally {
            pool.shutdownNow();
        }
        // 同一需求行两台车并发：seq_no 必须严格 1/2，不能撞 uq_assignment_seq
        assertThat(jdbc.queryForList("SELECT seq_no FROM assignment WHERE requirement_id = ? ORDER BY seq_no",
                Integer.class, UUID.fromString(requirementId))).containsExactly(1, 2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assignment WHERE requirement_id = ?",
                Integer.class, UUID.fromString(requirementId))).isEqualTo(2);
    }

    @Test
    @Order(16)
    void plannedMaintenanceInFutureDoesNotLockPump() {
        // 维修归倉庫維修部（pump:* 均为 DEPT 范围，泵車属 WH 部门）
        as(WH_HEAD);
        // 未来维修：只占 booking，泵車仍可派（V-01 只对已开工维修锁车）
        OffsetDateTime future = OffsetDateTime.now().plusDays(10);
        MasterDataDtos.MaintenanceCreate planned = new MasterDataDtos.MaintenanceCreate();
        planned.setPumpId(PUMP_105);
        planned.setType("MAINTENANCE");
        planned.setPlannedStart(future);
        planned.setPlannedEnd(future.plusHours(4));
        pumpService.createMaintenance(planned);
        assertThat(pumpRepository.get(UUID.fromString(PUMP_105)).getAdminStatus()).isEqualTo("ACTIVE");

        // 已到开工时间：立即锁车
        OffsetDateTime started = OffsetDateTime.now().minusHours(1);
        MasterDataDtos.MaintenanceCreate ongoing = new MasterDataDtos.MaintenanceCreate();
        ongoing.setPumpId(PUMP_102);
        ongoing.setType("REPAIR");
        ongoing.setPlannedStart(started);
        ongoing.setPlannedEnd(started.plusHours(4));
        pumpService.createMaintenance(ongoing);
        assertThat(pumpRepository.get(UUID.fromString(PUMP_102)).getAdminStatus()).isEqualTo("MAINTENANCE_LOCK");
    }

    @Test
    @Order(17)
    void cancelReleasesEverythingAndBlocksFurtherDispatch() {
        as(OPS_MEMBER);
        String orderId = newOrder("2027-02-13", SITE_OPEN, MODEL_46, 1, "08:00", "12:00");
        OrderDtos.AssignmentView view = assign(orderId, PUMP_101, OP_001, null);

        OrderDtos.CancelRequest cancel = new OrderDtos.CancelRequest();
        cancel.setReason("客戶取消");
        orderService.cancel(UUID.fromString(orderId), cancel);

        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM resource_booking WHERE source_id = ?"
                + " AND status <> 'RELEASED'", Integer.class, view.getId())).isZero();
        expectBiz(ErrorCode.BIZ_409_STATE_CONFLICT, () -> assign(orderId, PUMP_101, OP_001, null));
    }

    @Test
    @Order(18)
    void candidateResponseDistinguishesOverlapFromGap() {
        as(OPS_MEMBER);
        String booked = newOrder("2027-03-20", SITE_OPEN, MODEL_46, 1, "09:00", "12:00");
        assign(booked, PUMP_101, OP_001, null);

        // 实重叠：10:00–13:00 与 09:00–12:00 相交 → OVERLAP（硬阻断，不可覆盖）
        String overlapping = newOrder("2027-03-20", SITE_OPEN, MODEL_46, 1, "10:00", "13:00");
        OrderDtos.PumpCandidateView overlapPump = candidatePump(overlapping, PUMP_101);
        assertThat(overlapPump.getConflictType()).isEqualTo("OVERLAP");
        assertThat(overlapPump.isUsable()).isFalse();
        assertThat(overlapPump.getRequiredGapMin()).isEqualTo(30);

        // 间隔不足：12:15 开始，距上一单结束仅 15 分钟 → GAP（负责人可填原因放行）
        String tight = newOrder("2027-03-20", SITE_OPEN, MODEL_46, 1, "12:15", "15:15");
        OrderDtos.PumpCandidateView gapPump = candidatePump(tight, PUMP_101);
        assertThat(gapPump.getConflictType()).isEqualTo("GAP");
        assertThat(gapPump.getActualGapMin()).isEqualTo(15);
        assertThat(gapPump.getRequiredGapMin()).isEqualTo(30);
        // 机手候选同一口径
        OrderDtos.OperatorCandidateView gapOperator = candidateOperator(tight, OP_001);
        assertThat(gapOperator.getConflictType()).isEqualTo("GAP");
        assertThat(gapOperator.getActualGapMin()).isEqualTo(15);
    }

    // ---------------- helpers ----------------

    /** 从真实账号载入权限上下文（角色 → 权限码 → 数据范围），与登录流程同一数据源。 */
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

    private String deptId(String code) {
        return jdbc.queryForObject("SELECT id::text FROM department WHERE code = ?", String.class, code);
    }

    private void confirmAs(String employeeNo, String orderId) {
        as(employeeNo);
        List<OrderDtos.TaskView> tasks = taskService.byOrder(UUID.fromString(orderId));
        assertThat(tasks).hasSize(1);
        taskService.confirm(tasks.get(0).getId());
    }

    private OrderDtos.TaskView taskOf(String orderId, String deptCode) {
        return taskService.byOrder(UUID.fromString(orderId)).stream()
                .filter(t -> deptCode.equals(t.getDeptCode())).findFirst()
                .orElseThrow(() -> new IllegalStateException("缺少部門任務 " + deptCode));
    }

    private OrderDtos.PumpCandidateView candidatePump(String orderId, String pumpId) {
        String requirementId = orderService.get(UUID.fromString(orderId)).getRequirements().get(0).getId().toString();
        return dispatchService.candidates(UUID.fromString(requirementId)).getPumps().stream()
                .filter(p -> pumpId.equals(p.getPumpId().toString())).findFirst()
                .orElseThrow(() -> new IllegalStateException("缺少泵車候選 " + pumpId));
    }

    private OrderDtos.OperatorCandidateView candidateOperator(String orderId, String operatorId) {
        String requirementId = orderService.get(UUID.fromString(orderId)).getRequirements().get(0).getId().toString();
        return dispatchService.candidates(UUID.fromString(requirementId)).getOperators().stream()
                .filter(o -> operatorId.equals(o.getOperatorId().toString())).findFirst()
                .orElseThrow(() -> new IllegalStateException("缺少機手候選 " + operatorId));
    }

    private String newOrder(String date, String siteId, String modelId, int pumpQty) {
        return newOrder(date, siteId, modelId, pumpQty, "08:00", "18:00");
    }

    private String newOrder(String date, String siteId, String modelId, int pumpQty, String from, String to) {
        OrderDtos.RequirementInput line = new OrderDtos.RequirementInput();
        line.setWorkDate(LocalDate.parse(date));
        line.setTimeFrom(LocalTime.parse(from));
        line.setTimeTo(LocalTime.parse(to));
        line.setPumpModelId(modelId);
        line.setPumpQty(pumpQty);
        OrderDtos.CreateRequest req = new OrderDtos.CreateRequest();
        req.setCustomerId(CUSTOMER);
        req.setSiteId(siteId);
        req.setSource("PHONE");
        req.setRequirements(java.util.Collections.singletonList(line));

        // 录单由销售部完成，电话确认由 Operation 完成（真实角色分工）
        as(SALES_MEMBER);
        OrderDtos.OrderView created = orderService.create(req);
        as(OPS_MEMBER);
        orderService.confirmCall(created.getId(), new OrderDtos.ConfirmCallRequest());
        return created.getId().toString();
    }

    private OrderDtos.AssignmentView assign(String orderId, String pumpId, String operatorId, String overrideReason) {
        return dispatchService.assign(request(orderService.get(UUID.fromString(orderId)), pumpId, operatorId,
                overrideReason));
    }

    private OrderDtos.AssignRequest request(OrderDtos.OrderView order, String pumpId, String operatorId,
                                            String overrideReason) {
        OrderDtos.AssignRequest req = new OrderDtos.AssignRequest();
        req.setRequirementId(order.getRequirements().get(0).getId().toString());
        req.setPumpId(pumpId);
        req.setOperatorId(operatorId);
        req.setOverrideReason(overrideReason);
        return req;
    }

    private OrderDtos.ResubmitRequest resubmit(String summary) {
        OrderDtos.ResubmitRequest req = new OrderDtos.ResubmitRequest();
        req.setSummary(summary);
        return req;
    }

    private OrderDtos.HoseWorkerCreate hoseWorker(String operatorId) {
        OrderDtos.HoseWorkerCreate req = new OrderDtos.HoseWorkerCreate();
        req.setOperatorId(operatorId);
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
