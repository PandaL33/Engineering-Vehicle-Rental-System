package hk.evr.app;

import hk.evr.app.api.dto.OrderDtos;
import hk.evr.app.service.DepartmentTaskService;
import hk.evr.app.service.DispatchService;
import hk.evr.app.service.OrderService;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.UserLevel;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.infra.db.entity.OperatorRow;
import hk.evr.infra.repository.DepartmentTaskRepository;
import hk.evr.infra.repository.DispatchRepository;
import hk.evr.infra.repository.OperatorRepository;
import hk.evr.infra.repository.OrderRepository;
import hk.evr.infra.repository.PumpRepository;
import hk.evr.infra.repository.ShortageRepository;
import hk.evr.app.config.StartupGuard;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M2 验收锚点（真 PG16）：硬约束、时段冲突、状态流转 T09/T10/T11、四部门会签、重启复核。
 *
 * <p>基线数据来自 {@code V4__seed_m2.sql}：ST-01 啟德天璽（指定 PM-46、要求驗機、占地 12×5、底盘 3.2）、
 * ST-02 荃灣工地（无限制）；P-101/P-102/P-105 为 PM-46，P-103 维修锁定，P-104 为 PM-36；
 * OP-001 BIG 有效、OP-002 SMALL、OP-003 证件过期、OP-004 在 ST-01 黑名单。
 */
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DispatchDbTest {

    private static final UUID ADMIN_ID = UUID.fromString("b0000000-0000-4000-8000-000000000001");
    private static final UUID MGMT_DEPT = UUID.fromString("d0000000-0000-4000-8000-000000000008");
    private static final UUID SALES_DEPT = UUID.fromString("d0000000-0000-4000-8000-000000000001");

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
        // H-01 小機手不可開大機
        String h01 = newOrder("2027-02-01", SITE_OPEN, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_H01_LEVEL_MISMATCH,
                () -> assign(h01, PUMP_101, OP_002, null, 0, 0));

        // V-01 維修鎖定
        String v01 = newOrder("2027-02-01", SITE_OPEN, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_V01_PUMP_UNAVAILABLE,
                () -> assign(v01, PUMP_103, OP_001, null, 0, 0));

        // V-03 地盤指定型號不符
        String v03 = newOrder("2027-02-01", SITE_STRICT, MODEL_36, 1);
        expectBiz(ErrorCode.BIZ_422_V03_MODEL_MISMATCH,
                () -> assign(v03, PUMP_104, OP_001, null, 0, 0));

        // V-05 底盤超高（P-105 3.5 > ST-01 3.2）
        String v05 = newOrder("2027-02-01", SITE_STRICT, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_V05_CHASSIS_EXCEEDED,
                () -> assign(v05, PUMP_105, OP_001, null, 0, 0));

        // V-06 驗機過期（P-102 2026-12-01）
        String v06 = newOrder("2027-02-01", SITE_STRICT, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_V06_INSPECTION_EXPIRED,
                () -> assign(v06, PUMP_102, OP_001, null, 0, 0));

        // H-03 證件過期（ST-01 要求驗機）
        String h03 = newOrder("2027-02-01", SITE_STRICT, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_H03_LICENSE_EXPIRED,
                () -> assign(h03, PUMP_101, OP_003, null, 0, 0));

        // H-02 黑名單（未覆蓋）
        String h02 = newOrder("2027-02-01", SITE_STRICT, MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_H02_BLACKLIST,
                () -> assign(h02, PUMP_101, OP_004, null, 0, 0));

        // H-05 機手休假
        String h05 = newOrder("2027-02-01", SITE_OPEN, MODEL_46, 1);
        OperatorRow op = operatorRepository.get(UUID.fromString(OP_001));
        op.setStatus("LEAVE");
        operatorRepository.update(op, ADMIN_ID);
        try {
            expectBiz(ErrorCode.BIZ_422_H05_OPERATOR_UNAVAILABLE,
                    () -> assign(h05, PUMP_101, OP_001, null, 0, 0));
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
        jdbc.update("INSERT INTO site (id, site_no, name, customer_id, requires_inspection, max_footprint_l,"
                        + " max_footprint_w, max_chassis_height, default_hose_workers, dept_id)"
                        + " VALUES (?, 'ST-NARROW', '窄巷工地', ?, false, 5.0, 3.0, 3.2, 0, ?)",
                narrowSite, UUID.fromString(CUSTOMER), SALES_DEPT);
        String order = newOrder("2027-02-02", narrowSite.toString(), MODEL_46, 1);
        expectBiz(ErrorCode.BIZ_422_V04_FOOTPRINT_EXCEEDED,
                () -> assign(order, PUMP_101, OP_001, null, 0, 0));
    }

    @Test
    @Order(3)
    void blacklistOverrideNeedsHeadAndReason() {
        String order = newOrder("2027-02-03", SITE_STRICT, MODEL_46, 1);
        OrderDtos.AssignmentView view = assign(order, PUMP_101, OP_004, "客戶書面同意", 0, 0);

        assertThat(view.getOverrideFlags()).contains("H-02");
        assertThat(view.getOverrideReason()).isEqualTo("客戶書面同意");
    }

    // ---------------- 时段冲突 ----------------

    @Test
    @Order(4)
    void overlappingSlotIsRejectedButAdjacentIsAllowed() {
        String first = newOrder("2027-02-04", SITE_OPEN, MODEL_46, 1, "09:00", "12:00");
        OrderDtos.AssignmentView assigned = assign(first, PUMP_101, OP_001, null, 0, 0);
        assertThat(assigned.getStatus()).isEqualTo("PENDING_REVIEW");

        // T09：全部需求行派满 → 订单进入 ASSIGNED
        assertThat(orderService.get(UUID.fromString(first)).getStatus()).isEqualTo("ASSIGNED");

        String overlapping = newOrder("2027-02-04", SITE_OPEN, MODEL_46, 1, "10:00", "13:00");
        expectBiz(ErrorCode.BIZ_409_SLOT_CONFLICT,
                () -> assign(overlapping, PUMP_101, OP_001, null, 0, 0));

        // 相邻时段（12:00 起，无缓冲）不算重叠
        String adjacent = newOrder("2027-02-04", SITE_OPEN, MODEL_46, 1, "12:00", "15:00");
        OrderDtos.AssignmentView ok = assign(adjacent, PUMP_101, OP_001, null, 0, 0);
        assertThat(ok.getStatus()).isEqualTo("PENDING_REVIEW");
    }

    // ---------------- T10 / T11 ----------------

    @Test
    @Order(5)
    void rejectReleasesBookingsAndApproveGeneratesFourTasks() {
        String orderId = newOrder("2027-02-05", SITE_OPEN, MODEL_46, 1, "08:00", "12:00");
        OrderDtos.AssignmentView view = assign(orderId, PUMP_101, OP_001, null, 0, 0);

        dispatchService.reject(UUID.fromString(orderId), "泵車調配衝突");
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("OP_CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM resource_booking WHERE source_type = 'ASSIGNMENT'"
                + " AND source_id = ? AND status <> 'RELEASED'", Integer.class, view.getId())).isZero();

        OrderDtos.AssignmentView again = assign(orderId, PUMP_101, OP_001, null, 0, 0);
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("ASSIGNED");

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

    @Test
    @Order(6)
    void departmentSignOffMovesOrderToReady() {
        String orderId = newOrder("2027-02-06", SITE_OPEN, MODEL_36, 1, "08:00", "12:00");
        assign(orderId, PUMP_104, OP_002, null, 0, 0);
        // P-104 为 PM-36（SMALL），需用小機手；ST-02 不要求驗機
        dispatchService.approve(UUID.fromString(orderId));

        List<OrderDtos.TaskView> tasks = taskService.byOrder(UUID.fromString(orderId));
        assertThat(tasks).hasSize(4);
        for (OrderDtos.TaskView task : tasks) {
            taskService.confirm(task.getId());
        }
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("READY");
    }

    @Test
    @Order(7)
    void departmentChecksEnforceTowingTimeAndHoseCount() {
        // X-07：ST-01 默认需 2 名駁喉工，实派 0 → 拒绝确认 HOSE
        String orderId = newOrder("2027-02-07", SITE_STRICT, MODEL_46, 1, "08:00", "12:00");
        assign(orderId, PUMP_101, OP_001, null, 0, 0);
        dispatchService.approve(UUID.fromString(orderId));
        OrderDtos.TaskView hose = taskService.byOrder(UUID.fromString(orderId)).stream()
                .filter(t -> "HOSE".equals(t.getDeptCode())).findFirst().orElseThrow();
        expectBiz(ErrorCode.BIZ_422_X07_HOSE_SHORT, () -> taskService.confirm(hose.getId()));

        // X-06：拖車時間晚於作業開始
        OrderDtos.TaskView towing = taskService.byOrder(UUID.fromString(orderId)).stream()
                .filter(t -> "TOW".equals(t.getDeptCode())).findFirst().orElseThrow();
        OrderDtos.TaskUpdateRequest update = new OrderDtos.TaskUpdateRequest();
        update.setPlannedAt(OffsetDateTime.parse("2027-02-07T09:00:00+08:00"));
        update.setVersion(towing.getVersion());
        taskService.update(towing.getId(), update);
        expectBiz(ErrorCode.BIZ_422_X06_TOW_TIME_CONFLICT, () -> taskService.confirm(towing.getId()));

        // 补给駁喉工（需求 2 人）后 HOSE 可确认
        String assignmentId = jdbc.queryForObject("SELECT id::text FROM assignment WHERE order_id = ?",
                String.class, UUID.fromString(orderId));
        dispatchService.addHoseWorker(UUID.fromString(assignmentId), hoseWorker(OP_002));
        dispatchService.addHoseWorker(UUID.fromString(assignmentId), hoseWorker(OP_004));
        assertThat(taskService.confirm(hose.getId()).getStatus()).isEqualTo("CONFIRMED");
    }

    @Test
    @Order(8)
    void departmentRejectSendsOrderBackToDispatch() {
        String orderId = newOrder("2027-02-08", SITE_OPEN, MODEL_46, 1, "08:00", "12:00");
        assign(orderId, PUMP_101, OP_001, null, 0, 0);
        dispatchService.approve(UUID.fromString(orderId));
        OrderDtos.TaskView bld = taskService.byOrder(UUID.fromString(orderId)).stream()
                .filter(t -> "BLD".equals(t.getDeptCode())).findFirst().orElseThrow();

        taskService.reject(bld.getId(), "圖紙未齊");
        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("ASSIGNED");
        assertThat(taskService.byOrder(UUID.fromString(orderId)))
                .filteredOn(t -> "PENDING".equals(t.getStatus())).isEmpty();
    }

    // ---------------- 缺口与重启复核 ----------------

    @Test
    @Order(9)
    void shortageAlertIsPersistedAndRestartGuardsStillPass() {
        // 需求 6 台 PM-46，可用 3 台（P-101/P-102/P-105 未停用）→ gap > 0
        String orderId = newOrder("2027-02-09", SITE_OPEN, MODEL_46, 6);
        assertThat(orderService.get(UUID.fromString(orderId)).getRequirements()).hasSize(1);
        assertThat(shortageRepository.pending(LocalDate.of(2027, 2, 9)))
                .as("缺口应落库（需求 6 台，可用 3 台）")
                .anyMatch(a -> a.getGap() > 0 && a.getWorkDate().equals(LocalDate.of(2027, 2, 9)));

        int assignments = jdbc.queryForObject("SELECT count(*) FROM assignment", Integer.class);
        // 重启复核：与应用启动同一入口（StartupGuard 内含 SchemaGuard + scope 列校验）重跑
        startupGuard.afterPropertiesSet();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assignment", Integer.class)).isEqualTo(assignments);

        // 排他约束仍在生效（触发器 + EXCLUDE 未被迁移破坏）
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_constraint WHERE conname = 'ex_booking_no_overlap'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_trigger WHERE tgname = 'trg_assignment_booking_guard'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @Order(10)
    void cancelReleasesEverythingAndBlocksFurtherDispatch() {
        String orderId = newOrder("2027-02-10", SITE_OPEN, MODEL_46, 1, "08:00", "12:00");
        OrderDtos.AssignmentView view = assign(orderId, PUMP_101, OP_001, null, 0, 0);

        OrderDtos.CancelRequest cancel = new OrderDtos.CancelRequest();
        cancel.setReason("客戶取消");
        orderService.cancel(UUID.fromString(orderId), cancel);

        assertThat(orderService.get(UUID.fromString(orderId)).getStatus()).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM resource_booking WHERE source_id = ?"
                + " AND status <> 'RELEASED'", Integer.class, view.getId())).isZero();
        expectBiz(ErrorCode.BIZ_409_STATE_CONFLICT,
                () -> assign(orderId, PUMP_101, OP_001, null, 0, 0));
    }

    // ---------------- helpers ----------------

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
        OrderDtos.OrderView created = orderService.create(req);
        orderService.confirmCall(created.getId(), new OrderDtos.ConfirmCallRequest());
        return created.getId().toString();
    }

    private OrderDtos.AssignmentView assign(String orderId, String pumpId, String operatorId, String overrideReason,
                                            int bufferBefore, int bufferAfter) {
        OrderDtos.OrderView order = orderService.get(UUID.fromString(orderId));
        OrderDtos.AssignRequest req = new OrderDtos.AssignRequest();
        req.setRequirementId(order.getRequirements().get(0).getId().toString());
        req.setPumpId(pumpId);
        req.setOperatorId(operatorId);
        req.setOverrideReason(overrideReason);
        req.setBufferBeforeMin(bufferBefore);
        req.setBufferAfterMin(bufferAfter);
        return dispatchService.assign(req);
    }

    private OrderDtos.HoseWorkerCreate hoseWorker(String operatorId) {
        OrderDtos.HoseWorkerCreate req = new OrderDtos.HoseWorkerCreate();
        req.setOperatorId(operatorId);
        return req;
    }

    private void expectBiz(ErrorCode code, Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode()).isEqualTo(code));
    }
}
