package hk.evr.app.api.dto;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** 报价 / 财务销售订单 / Invoice DTO（§3.7 / §7.5）。 */
public final class BillingDtos {

    private BillingDtos() {
    }

    @Getter
    @Setter
    public static class CreateQuotationRequest {
        private String orderId;
    }

    @Getter
    @Setter
    public static class LineDiscount {
        private String lineId;
        private BigDecimal discountAmount;
    }

    @Getter
    @Setter
    public static class QuotationUpdateRequest {
        private BigDecimal discountAmount;
        private List<LineDiscount> lines;
        private Integer version;
    }

    @Getter
    @Setter
    public static class CreateSalesOrderRequest {
        private String quotationId;
    }

    @Getter
    @Setter
    public static class CreateInvoiceRequest {
        private String financeSoId;
    }

    @Getter
    @Setter
    public static class SignRequest {
        private String fileId;
    }

    @Getter
    @Setter
    public static class VoidRequest {
        private String reason;
    }

    @Getter
    @Setter
    public static class ReviewRequest {
        /** APPROVED / REJECTED。 */
        private String decision;
        private String note;
    }

    @Getter
    @Setter
    public static class LineView {
        private String id;
        private Integer lineNo;
        private String itemType;
        private String description;
        private BigDecimal qty;
        private String unit;
        private BigDecimal unitPrice;
        private BigDecimal discountAmount;
        private BigDecimal amount;
        private String sourceType;
        private String sourceId;
        private Boolean priceDeviationFlag;
        private Map<String, Object> ruleSnapshot;
        private String quotationLineId;
        private String sourceSoLineId;
    }

    @Getter
    @Setter
    public static class QuotationView {
        private String id;
        private String quoteNo;
        private String orderId;
        private String orderNo;
        private String customerName;
        private String currency;
        private BigDecimal subtotal;
        private BigDecimal discountAmount;
        private BigDecimal total;
        private String status;
        private String sapQuoteNo;
        private BigDecimal sapQuoteAmount;
        private OffsetDateTime createdAt;
        private OffsetDateTime approvedAt;
        private Integer version;
        private List<LineView> lines;
    }

    @Getter
    @Setter
    public static class SalesOrderView {
        private String id;
        private String soNo;
        private String orderId;
        private String orderNo;
        private String quotationId;
        private String quoteNo;
        private String customerName;
        private String currency;
        private BigDecimal subtotal;
        private BigDecimal discountAmount;
        private BigDecimal total;
        private String status;
        private OffsetDateTime createdAt;
        private OffsetDateTime approvedAt;
        private Integer version;
        private List<LineView> lines;
    }

    @Getter
    @Setter
    public static class SignatureView {
        private String id;
        private Integer invoiceVersion;
        private String signerId;
        private String fileId;
        private String signHash;
        private OffsetDateTime signedAt;
    }

    @Getter
    @Setter
    public static class InvoiceView {
        private String id;
        private String invoiceNo;
        private Integer invoiceSeq;
        private String financeSoId;
        private String soNo;
        private String orderId;
        private String orderNo;
        private String customerName;
        private String billingName;
        private String billingAddress;
        private String currency;
        private BigDecimal subtotal;
        private BigDecimal discountAmount;
        private BigDecimal taxAmount;
        private BigDecimal total;
        private LocalDate dueDate;
        private String status;
        private OffsetDateTime issuedAt;
        private OffsetDateTime createdAt;
        private Integer version;
        private List<LineView> lines;
        private List<SignatureView> signatures;
    }

    /** 三层金额对账预览：不阻断，只暴露差异。 */
    @Getter
    @Setter
    public static class ReconcilePreview {
        private String orderId;
        private BigDecimal quotationTotal;
        private BigDecimal salesOrderTotal;
        private BigDecimal invoiceTotal;
        private List<String> problems;
        private boolean consistent;
    }
}
