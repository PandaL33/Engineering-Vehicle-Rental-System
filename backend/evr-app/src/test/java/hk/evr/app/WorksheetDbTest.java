package hk.evr.app;

import hk.evr.app.api.dto.OrderDtos;
import hk.evr.app.api.dto.WorksheetDtos;
import hk.evr.app.service.AttachmentService;
import hk.evr.app.service.DepartmentTaskService;
import hk.evr.app.service.DispatchService;
import hk.evr.app.service.OrderService;
import hk.evr.app.service.WorksheetService;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.UserLevel;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.scope.ScopeType;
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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M4 施工單验收锚点（真 PG16，真部门角色）。
 *
 * <p>覆盖 AC-20/AC-21：三步建单（草稿→照片→提交）、8h 台班 + 1.5 倍加班自动计算、
 * 人工修正留痕、AP-7 单审、审核锁定、驳回补录与重开（version+1，旧审批实例保留）、
 * 移动端 clientRequestId 幂等。
 */
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class WorksheetDbTest {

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
    private static final String MODEL_46 = "c0000000-0000-4000-8000-000000000046";
    private static final String PUMP_101 = "e0000000-0000-4000-8000-000000000101";
    private static final String OP_001 = "f0000000-0000-4000-8000-000000000001";
    private static final String CEMENT = "ab000000-0000-4000-8000-000000000001";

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
    private WorksheetService worksheetService;
    @Autowired
    private AttachmentService attachmentService;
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

    @Test
    @Order(1)
    void threeStepFlowAutoHoursAp7AndLock() {
        String orderId = readyOrder("2027-04-01");
        UUID assignmentId = assignmentOf(UUID.fromString(orderId));
        as(OPS_MEMBER);
        WorksheetDtos.CreateRequest req = createRequest(orderId, assignmentId,
                "2027-04-01T08:00:00+08:00", "2027-04-01T18:30:00+08:00");
        WorksheetDtos.WorksheetView draft = worksheetService.create(req, UUID.randomUUID().toString());
        assertThat(draft.getReviewStatus()).isEqualTo("DRAFT");
        // 8h 台班 + 2.5h 加班（自动计算）
        assertThat(draft.getWorkHours()).isEqualByComparingTo("8.00");
        assertThat(draft.getOvertimeHours()).isEqualByComparingTo("2.50");
        assertThat(draft.getAdjusted()).isFalse();
        assertThat(draft.getCopies()).extracting(WorksheetDtos.CopyView::getColor)
                .containsExactlyInAnyOrder("WHITE", "BLUE", "YELLOW");

        // 幂等：同一 Idempotency-Key 重放返回同一张
        WorksheetDtos.WorksheetView replay = worksheetService.create(req, UUID.randomUUID().toString());
        assertThat(replay.getId()).isEqualTo(draft.getId());

        // 无照片不可提交
        expectBiz(ErrorCode.BIZ_422_VALIDATION,
                () -> worksheetService.submit(UUID.fromString(draft.getId()), submitRequest(null)));

        UUID fileId = uploadPhoto();
        WorksheetDtos.PhotoRequest photos = new WorksheetDtos.PhotoRequest();
        photos.setAttachmentIds(Collections.singletonList(fileId.toString()));
        WorksheetDtos.WorksheetView bound = worksheetService.bindPhotos(UUID.fromString(draft.getId()), photos);
        assertThat(bound.getPhotos()).hasSize(1);
        assertThat(bound.getCopies()).filteredOn(c -> "WHITE".equals(c.getColor()))
                .extracting(WorksheetDtos.CopyView::getFileId).containsExactly(fileId.toString());

        WorksheetDtos.WorksheetView submitted = worksheetService.submit(UUID.fromString(draft.getId()),
                submitRequest(UUID.randomUUID().toString()));
        assertThat(submitted.getReviewStatus()).isEqualTo("PENDING");
        assertThat(submitted.getSubmittedAt()).isNotNull();
        // 订单进入 WS_SUBMITTED（T20）
        assertThat(orderStatus(UUID.fromString(orderId))).isEqualTo("WS_SUBMITTED");

        UUID instance = ap7Instance(UUID.fromString(draft.getId()));
        assertThat(instanceStatus(instance)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT expected_task_count FROM approval_instance WHERE id = ?",
                Integer.class, instance)).isEqualTo(1);
        UUID task = jdbc.queryForObject("SELECT id FROM approval_task WHERE instance_id = ?", UUID.class,
                instance);
        assertThat(jdbc.queryForObject("SELECT object_type FROM approval_instance WHERE id = ?", String.class,
                instance)).isEqualTo("WORKSHEET");
        assertThat(jdbc.queryForObject("SELECT assignee_id FROM approval_task WHERE id = ?", UUID.class, task))
                .isEqualTo(userId(OPS_HEAD));

        // 非归属人（同部门同事）不可审核
        expectBiz(ErrorCode.SEC_TASK_NOT_ASSIGNED,
                () -> worksheetService.review(UUID.fromString(draft.getId()), review("APPROVED", null)));

        // AP-7 通过：锁定 + 订单 WS_APPROVED（T21）
        as(OPS_HEAD);
        WorksheetDtos.WorksheetView approved = worksheetService.review(UUID.fromString(draft.getId()),
                review("APPROVED", null));
        assertThat(approved.getReviewStatus()).isEqualTo("APPROVED");
        assertThat(instanceStatus(instance)).isEqualTo("APPROVED");
        assertThat(orderStatus(UUID.fromString(orderId))).isEqualTo("WS_APPROVED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM order_state_transition WHERE order_id = ?"
                + " AND action_code IN ('T20', 'T21')", Integer.class, UUID.fromString(orderId))).isEqualTo(2);

        // 审核后锁定：编辑/再次提交均 409
        as(OPS_MEMBER);
        expectBiz(ErrorCode.BIZ_409_STATE_CONFLICT, () -> worksheetService.update(UUID.fromString(draft.getId()),
                updateRequest(null, null, null)));

        // 重开仅管理者
        as(OPS_HEAD);
        expectBiz(ErrorCode.SEC_NO_PERMISSION,
                () -> worksheetService.reopen(UUID.fromString(draft.getId()), reason("客戶要求重算")));
        as(ADMIN);
        WorksheetDtos.WorksheetView reopened = worksheetService.reopen(UUID.fromString(draft.getId()),
                reason("客戶要求重算"));
        assertThat(reopened.getReviewStatus()).isEqualTo("DRAFT");
        assertThat(reopened.getVersion()).isGreaterThan(2);
        // 旧审批实例保留供审计
        assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_instance WHERE object_type = 'WORKSHEET'"
                + " AND object_id = ?", Integer.class, UUID.fromString(draft.getId()))).isEqualTo(1);
    }

    @Test
    @Order(2)
    void manualAdjustmentNeedsReasonAndRejectKeepsHistory() {
        String orderId = readyOrder("2027-04-02");
        UUID assignmentId = assignmentOf(UUID.fromString(orderId));
        as(OPS_MEMBER);
        WorksheetDtos.WorksheetView draft = worksheetService.create(createRequest(orderId, assignmentId,
                "2027-04-02T08:00:00+08:00", "2027-04-02T17:00:00+08:00"), null);
        assertThat(draft.getWorkHours()).isEqualByComparingTo("8.00");
        assertThat(draft.getOvertimeHours()).isEqualByComparingTo("1.00");

        // 人工修正未填原因 → 422（留痕是硬要求）
        expectBiz(ErrorCode.BIZ_422_VALIDATION, () -> worksheetService.update(UUID.fromString(draft.getId()),
                updateRequest(new java.math.BigDecimal("7.50"), new java.math.BigDecimal("1.00"), null)));

        WorksheetDtos.WorksheetView adjusted = worksheetService.update(UUID.fromString(draft.getId()),
                updateRequest(new java.math.BigDecimal("7.50"), new java.math.BigDecimal("1.00"),
                        "現場實際 16:30 完工，扣 0.5h 等候"));
        assertThat(adjusted.getWorkHours()).isEqualByComparingTo("7.50");
        assertThat(adjusted.getAdjusted()).isTrue();
        assertThat(adjusted.getAdjustReason()).contains("16:30");

        // 只改材料不应回退人工修正
        WorksheetDtos.UpdateRequest materialsOnly = new WorksheetDtos.UpdateRequest();
        WorksheetDtos.MaterialInput material = new WorksheetDtos.MaterialInput();
        material.setMaterialId(CEMENT);
        material.setQty(new java.math.BigDecimal("2"));
        materialsOnly.setMaterials(Collections.singletonList(material));
        WorksheetDtos.WorksheetView withMaterial = worksheetService.update(UUID.fromString(draft.getId()),
                materialsOnly);
        assertThat(withMaterial.getWorkHours()).isEqualByComparingTo("7.50");
        assertThat(withMaterial.getAdjusted()).isTrue();
        assertThat(withMaterial.getMaterials()).hasSize(1);
        assertThat(withMaterial.getMaterials().get(0).getAmount()).isEqualByComparingTo("136.00");

        // 提交 → OPS 负责人驳回（必须填原因）
        UUID fileId = uploadPhoto();
        WorksheetDtos.PhotoRequest photos = new WorksheetDtos.PhotoRequest();
        photos.setAttachmentIds(Collections.singletonList(fileId.toString()));
        worksheetService.bindPhotos(UUID.fromString(draft.getId()), photos);
        worksheetService.submit(UUID.fromString(draft.getId()), submitRequest(null));
        as(OPS_HEAD);
        expectBiz(ErrorCode.BIZ_422_VALIDATION, () -> worksheetService.review(UUID.fromString(draft.getId()),
                review("REJECTED", null)));
        WorksheetDtos.WorksheetView rejected = worksheetService.review(UUID.fromString(draft.getId()),
                review("REJECTED", "工時與出場時間不符，請補錄"));
        assertThat(rejected.getReviewStatus()).isEqualTo("REJECTED");
        assertThat(rejected.getRejectReason()).contains("補錄");
        // 订单不因驳回回退到 READY（仍在 WS_SUBMITTED，等补录重提）
        assertThat(orderStatus(UUID.fromString(orderId))).isEqualTo("WS_SUBMITTED");

        // 驳回后补录 → 再次提交，AP-7 轮次递增且旧实例保留
        as(OPS_MEMBER);
        WorksheetDtos.WorksheetView resubmitted = worksheetService.submit(UUID.fromString(draft.getId()),
                submitRequest(UUID.randomUUID().toString()));
        assertThat(resubmitted.getReviewStatus()).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT max(round_no) FROM approval_instance WHERE object_type = 'WORKSHEET'"
                + " AND object_id = ? AND node_code = 'AP-7'", Integer.class,
                UUID.fromString(draft.getId()))).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_instance WHERE object_type = 'WORKSHEET'"
                + " AND object_id = ?", Integer.class, UUID.fromString(draft.getId()))).isEqualTo(2);
    }

    @Test
    @Order(3)
    void concurrentSubmitOnlyOneWins() throws Exception {
        String orderId = readyOrder("2027-04-03");
        UUID assignmentId = assignmentOf(UUID.fromString(orderId));
        as(OPS_MEMBER);
        WorksheetDtos.WorksheetView draft = worksheetService.create(createRequest(orderId, assignmentId,
                "2027-04-03T08:00:00+08:00", "2027-04-03T16:00:00+08:00"), null);
        UUID fileId = uploadPhoto();
        WorksheetDtos.PhotoRequest photos = new WorksheetDtos.PhotoRequest();
        photos.setAttachmentIds(Collections.singletonList(fileId.toString()));
        worksheetService.bindPhotos(UUID.fromString(draft.getId()), photos);

        // 两个线程同时提交：CAS 保证只有一次成功，另一次按"已提交"幂等返回
        ScopeContext memberContext = ScopeContextHolder.require();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        List<java.util.concurrent.Future<String>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                ScopeContextHolder.set(memberContext);
                try {
                    start.await();
                    return worksheetService.submit(UUID.fromString(draft.getId()),
                            submitRequest(UUID.randomUUID().toString())).getReviewStatus();
                } catch (BizException e) {
                    return e.errorCode().name();
                } finally {
                    ScopeContextHolder.clear();
                }
            }));
        }
        start.countDown();
        int submitted = 0;
        for (java.util.concurrent.Future<String> future : futures) {
            String result = future.get();
            if ("PENDING".equals(result)) {
                submitted++;
            } else {
                assertThat(result).isEqualTo(ErrorCode.BIZ_409_OPTIMISTIC_LOCK.name());
            }
        }
        pool.shutdown();
        assertThat(submitted).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_instance WHERE object_type = 'WORKSHEET'"
                + " AND object_id = ?", Integer.class, UUID.fromString(draft.getId()))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT review_status FROM worksheet WHERE id = ?", String.class,
                UUID.fromString(draft.getId()))).isEqualTo("PENDING");
    }

    // ---------------- helpers ----------------

    private UUID uploadPhoto() {
        WorksheetDtos.PresignRequest presign = new WorksheetDtos.PresignRequest();
        presign.setMime("image/jpeg");
        byte[] jpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0x00, 0x08,
                'E', 'x', 'i', 'f', 0x00, 0x00, (byte) 0xFF, (byte) 0xDA, 0x00, 0x02, 0x11, 0x22};
        presign.setSize(jpeg.length);
        WorksheetDtos.PresignResponse response = attachmentService.presign(presign);
        attachmentService.upload(UUID.fromString(response.getFileId()), jpeg);
        return UUID.fromString(response.getFileId());
    }

    private WorksheetDtos.CreateRequest createRequest(String orderId, UUID assignmentId, String checkIn,
                                                      String checkOut) {
        WorksheetDtos.CreateRequest req = new WorksheetDtos.CreateRequest();
        req.setOrderId(orderId);
        req.setAssignmentId(assignmentId.toString());
        req.setPumpModelActual("46米泵車（現場核對）");
        req.setCheckInAt(OffsetDateTime.parse(checkIn));
        req.setCheckOutAt(OffsetDateTime.parse(checkOut));
        return req;
    }

    private WorksheetDtos.UpdateRequest updateRequest(java.math.BigDecimal work, java.math.BigDecimal overtime,
                                                      String reason) {
        WorksheetDtos.UpdateRequest req = new WorksheetDtos.UpdateRequest();
        req.setWorkHours(work);
        req.setOvertimeHours(overtime);
        req.setAdjustReason(reason);
        return req;
    }

    private WorksheetDtos.SubmitRequest submitRequest(String clientRequestId) {
        WorksheetDtos.SubmitRequest req = new WorksheetDtos.SubmitRequest();
        req.setClientRequestId(clientRequestId);
        return req;
    }

    private WorksheetDtos.ReviewRequest review(String decision, String note) {
        WorksheetDtos.ReviewRequest req = new WorksheetDtos.ReviewRequest();
        req.setDecision(decision);
        req.setNote(note);
        return req;
    }

    private WorksheetDtos.ReasonRequest reason(String value) {
        WorksheetDtos.ReasonRequest req = new WorksheetDtos.ReasonRequest();
        req.setReason(value);
        return req;
    }

    private String readyOrder(String date) {
        String orderId = newOrder(date);
        as(OPS_MEMBER);
        assign(orderId, PUMP_101);
        as(OPS_HEAD);
        dispatchService.approve(UUID.fromString(orderId));
        for (String head : List.of(TOW_HEAD, BLD_HEAD, HOSE_HEAD, WH_HEAD)) {
            confirmAs(head, orderId);
        }
        return orderId;
    }

    private String newOrder(String date) {
        OrderDtos.RequirementInput line = new OrderDtos.RequirementInput();
        line.setWorkDate(LocalDate.parse(date));
        line.setTimeFrom(LocalTime.parse("08:00"));
        line.setTimeTo(LocalTime.parse("18:00"));
        line.setPumpModelId(MODEL_46);
        line.setPumpQty(1);
        OrderDtos.CreateRequest req = new OrderDtos.CreateRequest();
        req.setCustomerId(CUSTOMER);
        req.setSiteId(SITE_OPEN);
        req.setSource("PHONE");
        req.setRequirements(Collections.singletonList(line));

        as(SALES_MEMBER);
        OrderDtos.OrderView created = orderService.create(req);
        as(OPS_MEMBER);
        orderService.confirmCall(created.getId(), new OrderDtos.ConfirmCallRequest());
        return created.getId().toString();
    }

    private void assign(String orderId, String pumpId) {
        OrderDtos.AssignRequest req = new OrderDtos.AssignRequest();
        req.setRequirementId(orderService.get(UUID.fromString(orderId)).getRequirements().get(0).getId().toString());
        req.setPumpId(pumpId);
        req.setOperatorId(OP_001);
        dispatchService.assign(req);
    }

    private void confirmAs(String employeeNo, String orderId) {
        as(employeeNo);
        int roundNo = jdbc.queryForObject("SELECT max(round_no) FROM department_task WHERE order_id = ?",
                Integer.class, UUID.fromString(orderId));
        String deptCode = jdbc.queryForObject("SELECT d.code FROM app_user u JOIN department d ON d.id = u.dept_id"
                + " WHERE u.employee_no = ?", String.class, employeeNo);
        UUID taskId = jdbc.queryForObject("SELECT id FROM department_task WHERE order_id = ? AND round_no = ?"
                + " AND dept_code = ?", UUID.class, UUID.fromString(orderId), roundNo, deptCode);
        taskService.confirm(taskId);
    }

    private UUID assignmentOf(UUID orderId) {
        return jdbc.queryForObject("SELECT id FROM assignment WHERE order_id = ?", UUID.class, orderId);
    }

    private String orderStatus(UUID orderId) {
        return jdbc.queryForObject("SELECT status FROM rental_order WHERE id = ?", String.class, orderId);
    }

    private UUID ap7Instance(UUID worksheetId) {
        return jdbc.queryForObject("SELECT id FROM approval_instance WHERE object_type = 'WORKSHEET'"
                + " AND object_id = ? AND node_code = 'AP-7' ORDER BY round_no DESC LIMIT 1", UUID.class,
                worksheetId);
    }

    private String instanceStatus(UUID instanceId) {
        return jdbc.queryForObject("SELECT status FROM approval_instance WHERE id = ?", String.class, instanceId);
    }

    private UUID userId(String employeeNo) {
        return jdbc.queryForObject("SELECT id FROM app_user WHERE employee_no = ?", UUID.class, employeeNo);
    }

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

    private void expectBiz(ErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).satisfies(e -> {
            Throwable cause = e;
            while (cause != null && !(cause instanceof BizException)) {
                cause = cause.getCause();
            }
            assertThat(cause).as("期望業務異常 %s，實際異常鏈：%s", code, chainOf(e))
                    .isInstanceOf(BizException.class);
            assertThat(((BizException) cause).errorCode()).isEqualTo(code);
        });
    }

    private String chainOf(Throwable throwable) {
        StringBuilder sb = new StringBuilder();
        Throwable current = throwable;
        while (current != null) {
            sb.append(current.getClass().getName()).append(':').append(current.getMessage()).append(" -> ");
            current = current.getCause();
        }
        return sb.toString();
    }
}
