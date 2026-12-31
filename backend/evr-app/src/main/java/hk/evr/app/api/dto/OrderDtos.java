package hk.evr.app.api.dto;

import lombok.Data;

import javax.validation.Valid;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** 订单、派工与部门任务接口 DTO。 */
public final class OrderDtos {

    private OrderDtos() {
    }

    // ---------------- 订单 ----------------

    @Data
    public static class RequirementInput {
        @NotNull
        private LocalDate workDate;
        @NotNull
        private LocalTime timeFrom;
        @NotNull
        private LocalTime timeTo;
        @NotBlank
        private String pumpModelId;
        @Min(1)
        private Integer pumpQty;
        private Integer hoseWorkerQty;
        private Boolean needInspection;
        private String remark;
    }

    @Data
    public static class CreateRequest {
        @NotBlank
        private String customerId;
        @NotBlank
        private String siteId;
        private String supervisorName;
        private String supervisorPhone;
        private String source;
        private Boolean isUrgent;
        private String remark;
        private String rawMessage;
        @Valid
        @NotEmpty
        private List<RequirementInput> requirements;
    }

    @Data
    public static class UpdateRequest {
        private String supervisorName;
        private String supervisorPhone;
        private Boolean isUrgent;
        private String remark;
        private Integer version;
    }

    @Data
    public static class RequirementUpdate {
        private LocalDate workDate;
        private LocalTime timeFrom;
        private LocalTime timeTo;
        private Integer pumpQty;
        private Integer hoseWorkerQty;
        private Boolean needInspection;
        private String remark;
        private Integer version;
    }

    @Data
    public static class TransitionRequest {
        @NotBlank
        private String action;
        private String reason;
        private String payload;
    }

    @Data
    public static class ConfirmCallRequest {
        private OffsetDateTime callAt;
        private String supervisor;
        private String conclusion;
        private String reason;
    }

    @Data
    public static class CancelRequest {
        @NotBlank
        private String reason;
    }

    @Data
    public static class RequirementView {
        private UUID id;
        private Integer lineNo;
        private LocalDate workDate;
        private LocalTime timeFrom;
        private LocalTime timeTo;
        private OffsetDateTime windowStartAt;
        private OffsetDateTime windowEndAt;
        private UUID pumpModelId;
        private String pumpModelName;
        private String sizeClass;
        private Integer pumpQty;
        private Integer hoseWorkerQty;
        private Boolean needInspection;
        private String status;
        private String remark;
        private Integer version;

        private int assignedCount;
        private int requiredCount;
    }

    @Data
    public static class OrderView {
        private UUID id;
        private String orderNo;
        private String status;
        private UUID customerId;
        private String customerName;
        private UUID siteId;
        private String siteName;
        private String supervisorName;
        private String supervisorPhone;
        private String source;
        private Boolean isUrgent;
        private String remark;
        private UUID deptId;
        private UUID ownerDeptId;
        private OffsetDateTime createdAt;
        private Integer version;
        private List<RequirementView> requirements;
    }

    @Data
    public static class TransitionView {
        private String fromStatus;
        private String toStatus;
        private String actionCode;
        private String actorDept;
        private String reason;
        private OffsetDateTime createdAt;
    }

    // ---------------- 派工 ----------------

    @Data
    public static class PumpCandidateView {
        private UUID pumpId;
        private String pumpNo;
        private String modelName;
        private String sizeClass;
        private String adminStatus;
        private LocalDate inspectionExpiry;
        private boolean usable;
        private List<CheckView> checks;
        private OffsetDateTime nextBusyAt;
        private String conflictOrderNo;
        private String conflictWindow;
        /** OVERLAP＝实重叠（硬阻断不可覆盖）；GAP＝缓冲间隔不足（默认 409，Operation 负责人填原因可放行）。 */
        private String conflictType;
        private Integer requiredGapMin;
        private Integer actualGapMin;
    }

    @Data
    public static class OperatorCandidateView {
        private UUID operatorId;
        private String operatorNo;
        private String name;
        private String level;
        private String status;
        private Double distanceKm;
        private Double score;
        private boolean usable;
        private List<CheckView> checks;
        private String conflictType;
        private Integer requiredGapMin;
        private Integer actualGapMin;
    }

    @Data
    public static class CheckView {
        private String code;
        private String label;
        private boolean ok;
        private String reason;

        public CheckView() {
        }

        public CheckView(String code, String label, boolean ok, String reason) {
            this.code = code;
            this.label = label;
            this.ok = ok;
            this.reason = reason;
        }
    }

    @Data
    public static class CandidateRequest {
        @NotBlank
        private String requirementId;
    }

    @Data
    public static class CandidateResult {
        private UUID requirementId;
        private LocalDate workDate;
        private OffsetDateTime windowStartAt;
        private OffsetDateTime windowEndAt;
        private String windowWithBuffer;
        private int pumpQty;
        private List<PumpCandidateView> pumps;
        private List<OperatorCandidateView> operators;
        private List<String> shortageHints;
    }

    @Data
    public static class AssignRequest {
        @NotBlank
        private String requirementId;
        @NotBlank
        private String pumpId;
        @NotBlank
        private String operatorId;
        /** 保留欄位僅供拒絕：緩衝由服務端按轉場矩陣/字典計算，傳入即 422（M-04）。 */
        private Integer bufferBeforeMin;
        private Integer bufferAfterMin;
        private String overrideReason;
    }

    @Data
    public static class AssignUpdateRequest {
        private String pumpId;
        private String operatorId;
        /** 保留欄位僅供拒絕：緩衝由服務端計算，傳入即 422。 */
        private Integer bufferBeforeMin;
        private Integer bufferAfterMin;
        private String overrideReason;
        private Integer version;
    }

    @Data
    public static class ResubmitRequest {
        @NotBlank
        private String summary;
    }

    @Data
    public static class ResubmitResult {
        private UUID orderId;
        private String orderNo;
        private String status;
        private Integer roundNo;
        /** 派工內容指紋（64 位），非累加計數。 */
        private Long revisionSum;
    }

    @Data
    public static class AssignmentView {
        private UUID id;
        private UUID orderId;
        private String orderNo;
        private UUID requirementId;
        private LocalDate workDate;
        private OffsetDateTime workStartAt;
        private OffsetDateTime workEndAt;
        private UUID operatorId;
        private String operatorName;
        private UUID pumpId;
        private String pumpNo;
        private String status;
        private Integer bufferBeforeMin;
        private Integer bufferAfterMin;
        private List<String> overrideFlags;
        private String overrideReason;
        private Integer seqNo;
        private OffsetDateTime busyFrom;
        private OffsetDateTime busyTo;
        private List<HoseWorkerView> hoseWorkers;
        private Integer version;
    }

    @Data
    public static class HoseWorkerCreate {
        @NotBlank
        private String operatorId;
        private java.math.BigDecimal workHours;
    }

    @Data
    public static class HoseWorkerView {
        private UUID operatorId;
        private String operatorName;
        private java.math.BigDecimal workHours;
    }

    @Data
    public static class ApproveRequest {
        private String comment;
    }

    @Data
    public static class RejectRequest {
        @NotBlank
        private String reason;
    }

    // ---------------- 部门任务 ----------------

    @Data
    public static class TaskUpdateRequest {
        private OffsetDateTime plannedAt;
        private String payload;
        private Integer version;
    }

    @Data
    public static class TaskView {
        private UUID id;
        private UUID orderId;
        private String orderNo;
        private UUID assignmentId;
        private String deptCode;
        private String taskType;
        private String status;
        private OffsetDateTime plannedAt;
        private String payload;
        private OffsetDateTime confirmedAt;
        private String rejectReason;
        private Integer version;
    }

    @Data
    public static class ShortageView {
        private LocalDate workDate;
        private UUID pumpModelId;
        private String pumpModelName;
        private Integer demandQty;
        private Integer availQty;
        private Integer gap;
        private List<String> orderNos;
        private String level;
    }
}
