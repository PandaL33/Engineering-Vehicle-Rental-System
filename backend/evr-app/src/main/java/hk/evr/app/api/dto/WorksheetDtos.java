package hk.evr.app.api.dto;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** 施工單与移动端上传 DTO（§3.6 / AC-20）。 */
public final class WorksheetDtos {

    private WorksheetDtos() {
    }

    @Getter
    @Setter
    public static class CreateRequest {
        private String orderId;
        private String assignmentId;
        private String pumpModelActual;
        private OffsetDateTime checkInAt;
        private OffsetDateTime checkOutAt;
        private List<MaterialInput> materials;
    }

    @Getter
    @Setter
    public static class MaterialInput {
        private String materialId;
        private BigDecimal qty;
    }

    @Getter
    @Setter
    public static class UpdateRequest {
        private String pumpModelActual;
        private OffsetDateTime checkInAt;
        private OffsetDateTime checkOutAt;
        private BigDecimal workHours;
        private BigDecimal overtimeHours;
        /** 人工修正原因：工时与自动计算不一致时必填（留痕）。 */
        private String adjustReason;
        private List<MaterialInput> materials;
        private Integer version;
    }

    @Getter
    @Setter
    public static class PhotoRequest {
        private List<String> attachmentIds;
    }

    @Getter
    @Setter
    public static class SubmitRequest {
        private String clientRequestId;
    }

    @Getter
    @Setter
    public static class ReasonRequest {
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
    public static class MaterialView {
        private String materialId;
        private String code;
        private String name;
        private BigDecimal qty;
        private String unit;
        private BigDecimal unitPrice;
        private BigDecimal amount;
    }

    @Getter
    @Setter
    public static class CopyView {
        private String color;
        private String fileId;
        private String handedTo;
    }

    @Getter
    @Setter
    public static class PhotoView {
        private String id;
        private String url;
        private String sha256;
    }

    @Getter
    @Setter
    public static class WorksheetView {
        private String id;
        private String sheetNo;
        private String orderId;
        private String orderNo;
        private String customerName;
        private String siteName;
        private String assignmentId;
        private String pumpNo;
        private String operatorName;
        private String pumpModelActual;
        private OffsetDateTime checkInAt;
        private OffsetDateTime checkOutAt;
        private BigDecimal workHours;
        private BigDecimal overtimeHours;
        private Boolean adjusted;
        private String adjustReason;
        private String reviewStatus;
        private String rejectReason;
        private OffsetDateTime submittedAt;
        private Integer version;
        private List<MaterialView> materials;
        private List<CopyView> copies;
        private List<PhotoView> photos;
    }

    @Getter
    @Setter
    public static class MobileTaskView {
        private String assignmentId;
        private String orderId;
        private String orderNo;
        private String customerName;
        private String siteName;
        private java.time.LocalDate workDate;
        private java.time.LocalTime timeFrom;
        private java.time.LocalTime timeTo;
        private String pumpNo;
        private String assignmentStatus;
        private String worksheetId;
        private String sheetNo;
        private String reviewStatus;
    }

    @Getter
    @Setter
    public static class PresignRequest {
        private String mime;
        private long size;
    }

    /** 材料下拉选项（施工單材料行录入用）。 */
    @Getter
    @Setter
    public static class MaterialOption {
        private String id;
        private String code;
        private String name;
        private String unit;
        private BigDecimal price;
    }

    @Getter
    @Setter
    public static class PresignResponse {
        private String fileId;
        private String fileKey;
        private String uploadUrl;
    }
}
