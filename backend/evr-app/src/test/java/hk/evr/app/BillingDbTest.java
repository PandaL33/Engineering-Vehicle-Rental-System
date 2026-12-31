package hk.evr.app;

import hk.evr.app.api.dto.BillingDtos;
import hk.evr.app.api.dto.OrderDtos;
import hk.evr.app.api.dto.WorksheetDtos;
import hk.evr.app.service.AttachmentService;
import hk.evr.app.service.DepartmentTaskService;
import hk.evr.app.service.DispatchService;
import hk.evr.app.service.FinanceSalesOrderService;
import hk.evr.app.service.InvoiceService;
import hk.evr.app.service.OrderService;
import hk.evr.app.service.QuotationService;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M4 报价 / 销售订单 / Invoice 验收锚点（真 PG16，真部门角色）。
 *
 * <p>覆盖 AC-22 / AC-30：
 * <ul>
 *   <li>未审施工單阻断开单（NI-04）；</li>
 *   <li>协议价套用 + 偏差标记；</li>
 *   <li>报价 → 销售订单 → Invoice 逐行深拷贝，三层金额差异为 0；</li>
 *   <li>切换计价规则不影响已开票据（行级快照冻结）；</li>
 *   <li>无签名不可过审、发票号连续、作废留号、并发审核一成一败、0 元拒绝。</li>
 * </ul>
 */
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class BillingDbTest {

    private static final String ADMIN = "E0001";
    private static final String OPS_HEAD = "E0101";
    private static final String OPS_MEMBER = "E0102";
    private static final String SALES_MEMBER = "E0201";
    private static final String SALES_HEAD = "E0202";
    private static final String FIN_MEMBER = "E0301";
    private static final String FIN_HEAD = "E0302";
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
    private QuotationService quotationService;
    @Autowired
    private FinanceSalesOrderService salesOrderService;
    @Autowired
    private InvoiceService invoiceService;
    @Autowired
    private JdbcTemplate jdbc;

    /** 第一个全链路订单（供后续测试复用发票）。 */
    private static Chain first;
    private static String firstInvoiceNo;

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
    void deepCopyChainHasZeroDifferenceAndSnapshotFrozen() {
        first = prepareChain("2027-05-01");

        BillingDtos.QuotationView quotation = quotationService.get(first.quotationId);
        assertThat(quotation.getStatus()).isEqualTo("APPROVED");
        assertThat(quotation.getTotal()).isEqualByComparingTo("29536.00");
        BillingDtos.LineView pump = lineOf(quotation, "PUMP_HOUR");
        assertThat(pump.getQty()).isEqualByComparingTo("8.00");
        assertThat(pump.getUnitPrice()).isEqualByComparingTo("2600.00");
        assertThat(pump.getPriceDeviationFlag()).isTrue();
        BillingDtos.LineView overtime = lineOf(quotation, "OVERTIME");
        assertThat(overtime.getQty()).isEqualByComparingTo("2.00");
        assertThat(overtime.getUnitPrice()).isEqualByComparingTo("3900.00");
        BillingDtos.LineView material = lineOf(quotation, "MATERIAL");
        assertThat(material.getQty()).isEqualByComparingTo("2.00");
        assertThat(material.getAmount()).isEqualByComparingTo("136.00");
        assertThat(lineOf(quotation, "TOWING").getAmount()).isEqualByComparingTo("800.00");
        assertThat(lineOf(quotation, "HOSE")).isNull();
        assertThat(quotation.getLines()).extracting(BillingDtos.LineView::getRuleSnapshot)
                .allMatch(snapshot -> snapshot != null && snapshot.containsKey("standardHours"));

        BillingDtos.SalesOrderView so = salesOrderService.get(first.soId);
        assertThat(so.getStatus()).isEqualTo("APPROVED");
        assertThat(so.getTotal()).isEqualByComparingTo(quotation.getTotal());
        assertThat(so.getLines()).hasSameSizeAs(quotation.getLines());
        for (BillingDtos.LineView quoteLine : quotation.getLines()) {
            BillingDtos.LineView soLine = so.getLines().stream()
                    .filter(l -> quoteLine.getId().equals(l.getQuotationLineId())).findFirst().orElseThrow();
            assertThat(soLine.getUnitPrice()).isEqualByComparingTo(quoteLine.getUnitPrice());
            assertThat(soLine.getAmount()).isEqualByComparingTo(quoteLine.getAmount());
            assertThat(soLine.getDiscountAmount()).isEqualByComparingTo(quoteLine.getDiscountAmount());
        }

        BillingDtos.InvoiceView invoice = invoiceService.get(first.invoiceId);
        assertThat(invoice.getStatus()).isEqualTo("DRAFT");
        assertThat(invoice.getInvoiceNo()).isNull();
        assertThat(invoice.getTotal()).isEqualByComparingTo(so.getTotal());
        assertThat(invoice.getLines()).hasSameSizeAs(so.getLines());
        for (BillingDtos.LineView soLine : so.getLines()) {
            BillingDtos.LineView invoiceLine = invoice.getLines().stream()
                    .filter(l -> soLine.getId().equals(l.getSourceSoLineId())).findFirst().orElseThrow();
            assertThat(invoiceLine.getUnitPrice()).isEqualByComparingTo(soLine.getUnitPrice());
            assertThat(invoiceLine.getAmount()).isEqualByComparingTo(soLine.getAmount());
        }
        BillingDtos.ReconcilePreview preview = invoiceService.preview(first.orderId);
        assertThat(preview.isConsistent()).isTrue();
        assertThat(preview.getProblems()).isEmpty();

        // 订单已按 T21/T22/T23 推进
        assertThat(orderStatus(first.orderId)).isEqualTo("SO_DONE");

        // 切换计价规则（新规则次日生效）：已开票据金额不变（行级快照冻结）
        jdbc.update("INSERT INTO pricing_rule (id, code, standard_hours, overtime_multiplier, min_charge_hours,"
                + " base_hour_rate, night_surcharge_pct, holiday_surcharge_pct, towing_fee,"
                + " hose_fee_per_person, effective_from) VALUES (?, 'STANDARD', 8.0, 1.5, 8.0, 5000.00,"
                + " 0, 0, 900.00, 400.00, ?)", UUID.randomUUID(), LocalDate.parse("2027-06-01"));
        BillingDtos.InvoiceView afterChange = invoiceService.get(first.invoiceId);
        assertThat(afterChange.getTotal()).isEqualByComparingTo("29536.00");
        assertThat(lineOf(afterChange.getLines(), "PUMP_HOUR").getUnitPrice())
                .isEqualByComparingTo("2600.00");
        assertThat(afterChange.getLines()).allMatch(l -> l.getRuleSnapshot() == null
                || "2800.00".equals(String.valueOf(l.getRuleSnapshot().get("baseHourRate")))
                || l.getRuleSnapshot().isEmpty());
    }

    @Test
    @Order(2)
    void signatureRequiredThenIssueAllocatesContinuousNumbers() {
        // 无签名不可审：未签名时发票仍是 DRAFT，审批入口直接 409
        as(FIN_HEAD);
        expectBiz(ErrorCode.BIZ_409_STATE_CONFLICT, () -> invoiceService.approve(first.invoiceId));

        // 销售签名绑定当前版本 → PENDING_REVIEW + AP-10
        as(SALES_MEMBER);
        UUID signatureFile = uploadPhoto();
        BillingDtos.SignRequest sign = new BillingDtos.SignRequest();
        sign.setFileId(signatureFile.toString());
        BillingDtos.InvoiceView signed = invoiceService.sign(first.invoiceId, sign);
        assertThat(signed.getStatus()).isEqualTo("PENDING_REVIEW");
        assertThat(signed.getSignatures()).hasSize(1);
        assertThat(signed.getSignatures().get(0).getInvoiceVersion()).isEqualTo(signed.getVersion());
        assertThat(signed.getSignatures().get(0).getSignHash()).isNotBlank();
        UUID instance = jdbc.queryForObject("SELECT id FROM approval_instance WHERE object_type = 'INVOICE'"
                + " AND object_id = ? AND node_code = 'AP-10'", UUID.class, first.invoiceId);
        assertThat(jdbc.queryForObject("SELECT status FROM approval_instance WHERE id = ?", String.class,
                instance)).isEqualTo("PENDING");

        // 财务负责人审批通过：取号 + ISSUED + 订单 INVOICE_ISSUED
        as(FIN_HEAD);
        BillingDtos.InvoiceView issued = invoiceService.approve(first.invoiceId);
        assertThat(issued.getStatus()).isEqualTo("ISSUED");
        assertThat(issued.getInvoiceNo()).matches("INV\\d{6}-\\d{4}");
        assertThat(issued.getInvoiceSeq()).isNotNull();
        assertThat(issued.getIssuedAt()).isNotNull();
        assertThat(orderStatus(first.orderId)).isEqualTo("INVOICE_ISSUED");
        firstInvoiceNo = issued.getInvoiceNo();

        // 第二张发票：号码连续 +1（不跳号）
        Chain second = prepareChain("2027-05-02");
        as(SALES_MEMBER);
        BillingDtos.SignRequest sign2 = new BillingDtos.SignRequest();
        sign2.setFileId(uploadPhoto().toString());
        invoiceService.sign(second.invoiceId, sign2);
        as(FIN_HEAD);
        BillingDtos.InvoiceView issuedSecond = invoiceService.approve(second.invoiceId);
        assertThat(issuedSecond.getInvoiceSeq()).isEqualTo(issued.getInvoiceSeq() + 1);
        assertThat(issuedSecond.getInvoiceNo()).isNotEqualTo(issued.getInvoiceNo());

        // MV-19：作废保留原号码（不回收、不重排）
        as(FIN_MEMBER);
        BillingDtos.VoidRequest voidRequest = new BillingDtos.VoidRequest();
        voidRequest.setReason("客戶要求重開");
        BillingDtos.InvoiceView voided = invoiceService.voidInvoice(first.invoiceId, voidRequest);
        assertThat(voided.getStatus()).isEqualTo("VOID");
        assertThat(voided.getInvoiceNo()).isEqualTo(firstInvoiceNo);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice WHERE invoice_no = ?", Integer.class,
                firstInvoiceNo)).isEqualTo(1);
    }

    @Test
    @Order(3)
    void unapprovedWorksheetBlocksQuotationAndZeroAmountRejected() {
        String orderId = readyOrder("2027-05-06");
        UUID assignmentId = assignmentOf(UUID.fromString(orderId));
        as(OPS_MEMBER);
        WorksheetDtos.CreateRequest sheet = new WorksheetDtos.CreateRequest();
        sheet.setOrderId(orderId);
        sheet.setAssignmentId(assignmentId.toString());
        sheet.setPumpModelActual("46米泵車");
        sheet.setCheckInAt(OffsetDateTime.parse("2027-05-06T08:00:00+08:00"));
        sheet.setCheckOutAt(OffsetDateTime.parse("2027-05-06T18:00:00+08:00"));
        worksheetService.create(sheet, null);

        // 施工單仍为 DRAFT（未提交、未审核）→ 报价 422 且列出缺单派工
        as(SALES_MEMBER);
        BillingDtos.CreateQuotationRequest quotationReq = new BillingDtos.CreateQuotationRequest();
        quotationReq.setOrderId(orderId);
        expectBiz(ErrorCode.BIZ_422_VALIDATION, () -> quotationService.create(quotationReq));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM quotation WHERE order_id = ?", Integer.class,
                UUID.fromString(orderId))).isZero();

        // 0 元发票拒绝：伪造一张 APPROVED 且合计为 0 的销售订单（模拟上游异常数据）
        UUID fakeSo = UUID.randomUUID();
        UUID quotationId = first.quotationId;
        UUID quoteLineId = jdbc.queryForObject("SELECT id FROM quotation_line WHERE quotation_id = ? LIMIT 1",
                UUID.class, quotationId);
        jdbc.update("INSERT INTO finance_sales_order (id, so_no, order_id, quotation_id, currency, subtotal,"
                + " discount_amount, total, status, dept_id, owner_dept_id) VALUES (?, ?, ?, ?, 'HKD', 0, 0, 0,"
                + " 'APPROVED', (SELECT id FROM department WHERE code = 'FIN'),"
                + " (SELECT id FROM department WHERE code = 'FIN'))", fakeSo, "SO-FAKE-" + fakeSo,
                first.orderId, quotationId);
        jdbc.update("INSERT INTO finance_sales_order_line (id, finance_so_id, quotation_line_id, line_no,"
                + " item_type, description, qty, unit, unit_price_snapshot, rule_snapshot, discount_amount, amount,"
                + " source_type) VALUES (?, ?, ?, 1, 'OTHER', '零元行', 1, '次', 0, '{}', 0, 0, 'MANUAL')",
                UUID.randomUUID(), fakeSo, quoteLineId);
        as(FIN_MEMBER);
        BillingDtos.CreateInvoiceRequest invoiceReq = new BillingDtos.CreateInvoiceRequest();
        invoiceReq.setFinanceSoId(fakeSo.toString());
        expectBiz(ErrorCode.BIZ_422_VALIDATION, () -> invoiceService.create(invoiceReq));
    }

    @Test
    @Order(4)
    void concurrentInvoiceApproveOnlyOneIssues() throws Exception {
        Chain third = prepareChain("2027-05-08");
        as(SALES_MEMBER);
        BillingDtos.SignRequest sign = new BillingDtos.SignRequest();
        sign.setFileId(uploadPhoto().toString());
        invoiceService.sign(third.invoiceId, sign);

        as(FIN_HEAD);
        ScopeContext finHeadContext = ScopeContextHolder.require();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                ScopeContextHolder.set(finHeadContext);
                try {
                    start.await();
                    invoiceService.approve(third.invoiceId);
                    return "ISSUED";
                } catch (BizException e) {
                    return e.errorCode().name();
                } finally {
                    ScopeContextHolder.clear();
                }
            }));
        }
        start.countDown();
        int issued = 0;
        for (Future<String> future : futures) {
            String result = future.get();
            if ("ISSUED".equals(result)) {
                issued++;
            } else {
                assertThat(result).isIn(ErrorCode.BIZ_409_STATE_CONFLICT.name(),
                        ErrorCode.BIZ_409_TASK_ALREADY_DECIDED.name(),
                        ErrorCode.BIZ_409_INSTANCE_CLOSED.name());
            }
        }
        pool.shutdown();
        assertThat(issued).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice WHERE id = ? AND status = 'ISSUED'",
                Integer.class, third.invoiceId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice WHERE invoice_no IS NOT NULL"
                + " AND invoice_seq IS NOT NULL", Integer.class)).isGreaterThanOrEqualTo(3);
    }

    // ---------------- 全链路准备 ----------------

    private static final class Chain {
        private UUID orderId;
        private UUID worksheetId;
        private UUID quotationId;
        private UUID soId;
        private UUID invoiceId;
    }

    private Chain prepareChain(String date) {
        String orderId = readyOrder(date);
        Chain chain = new Chain();
        chain.orderId = UUID.fromString(orderId);

        as(OPS_MEMBER);
        UUID assignmentId = assignmentOf(chain.orderId);
        WorksheetDtos.CreateRequest sheet = new WorksheetDtos.CreateRequest();
        sheet.setOrderId(orderId);
        sheet.setAssignmentId(assignmentId.toString());
        sheet.setPumpModelActual("46米泵車（現場核對）");
        sheet.setCheckInAt(OffsetDateTime.parse(date + "T08:00:00+08:00"));
        sheet.setCheckOutAt(OffsetDateTime.parse(date + "T18:00:00+08:00"));
        WorksheetDtos.MaterialInput material = new WorksheetDtos.MaterialInput();
        material.setMaterialId(CEMENT);
        material.setQty(new java.math.BigDecimal("2"));
        sheet.setMaterials(Collections.singletonList(material));
        WorksheetDtos.WorksheetView draft = worksheetService.create(sheet, UUID.randomUUID().toString());
        chain.worksheetId = UUID.fromString(draft.getId());

        WorksheetDtos.PhotoRequest photos = new WorksheetDtos.PhotoRequest();
        photos.setAttachmentIds(Collections.singletonList(uploadPhoto().toString()));
        worksheetService.bindPhotos(chain.worksheetId, photos);
        worksheetService.submit(chain.worksheetId, submitRequest(UUID.randomUUID().toString()));
        as(OPS_HEAD);
        worksheetService.review(chain.worksheetId, review("APPROVED", null));

        as(SALES_MEMBER);
        BillingDtos.CreateQuotationRequest quotationReq = new BillingDtos.CreateQuotationRequest();
        quotationReq.setOrderId(orderId);
        chain.quotationId = UUID.fromString(quotationService.create(quotationReq).getId());
        quotationService.submit(chain.quotationId);
        as(SALES_HEAD);
        quotationService.review(chain.quotationId, reviewRequest("APPROVED", null));
        assertThat(orderStatus(chain.orderId)).isEqualTo("QUOTE_DONE");

        as(FIN_MEMBER);
        BillingDtos.CreateSalesOrderRequest soReq = new BillingDtos.CreateSalesOrderRequest();
        soReq.setQuotationId(chain.quotationId.toString());
        chain.soId = UUID.fromString(salesOrderService.create(soReq).getId());
        salesOrderService.submit(chain.soId);
        as(FIN_HEAD);
        salesOrderService.review(chain.soId, reviewRequest("APPROVED", null));
        assertThat(orderStatus(chain.orderId)).isEqualTo("SO_DONE");

        as(FIN_MEMBER);
        BillingDtos.CreateInvoiceRequest invoiceReq = new BillingDtos.CreateInvoiceRequest();
        invoiceReq.setFinanceSoId(chain.soId.toString());
        chain.invoiceId = UUID.fromString(invoiceService.create(invoiceReq).getId());
        return chain;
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

    private BillingDtos.LineView lineOf(BillingDtos.QuotationView quotation, String itemType) {
        return quotation.getLines().stream().filter(l -> itemType.equals(l.getItemType())).findFirst()
                .orElse(null);
    }

    private BillingDtos.LineView lineOf(List<BillingDtos.LineView> lines, String itemType) {
        return lines.stream().filter(l -> itemType.equals(l.getItemType())).findFirst().orElseThrow();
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

    private BillingDtos.ReviewRequest reviewRequest(String decision, String note) {
        BillingDtos.ReviewRequest req = new BillingDtos.ReviewRequest();
        req.setDecision(decision);
        req.setNote(note);
        return req;
    }

    private UUID assignmentOf(UUID orderId) {
        return jdbc.queryForObject("SELECT id FROM assignment WHERE order_id = ?", UUID.class, orderId);
    }

    private String orderStatus(UUID orderId) {
        return jdbc.queryForObject("SELECT status FROM rental_order WHERE id = ?", String.class, orderId);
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
            assertThat(cause).as("期望業務異常 %s", code).isInstanceOf(BizException.class);
            assertThat(((BizException) cause).errorCode()).isEqualTo(code);
        });
    }
}
