package hk.evr.app.api.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** M2 主数据与订单接口 DTO（客户 / 地盤 / 泵車 / 機手）。 */
public final class MasterDataDtos {

    private MasterDataDtos() {
    }

    // ---------------- 客户 ----------------

    @Data
    public static class CustomerCreate {
        @NotBlank
        @Size(max = 120)
        private String name;
        private String nameEn;
        private String sapCode;
        private String contactPerson;
        private String phone;
        private String billingAddress;
        private Integer paymentTermDays;
        private String currency;
        private String creditStatus;
    }

    @Data
    public static class CustomerUpdate {
        @NotBlank
        @Size(max = 120)
        private String name;
        private String nameEn;
        private String sapCode;
        private String contactPerson;
        private String phone;
        private String billingAddress;
        private Integer paymentTermDays;
        private String creditStatus;
        private String status;
        private Integer version;
    }

    @Data
    public static class CustomerView {
        private UUID id;
        private String customerNo;
        private String name;
        private String nameEn;
        private String sapCode;
        private String contactPerson;
        private String phone;
        private String billingAddress;
        private Integer paymentTermDays;
        private String currency;
        private String creditStatus;
        private String status;
        private UUID deptId;
        private OffsetDateTime createdAt;
        private Integer version;
    }

    @Data
    public static class DuplicateHit {
        private UUID customerId;
        private String customerNo;
        private String name;
        private String phone;
        private String reason;
    }

    // ---------------- 地盤 ----------------

    @Data
    public static class SiteCreate {
        @NotBlank
        private String name;
        @NotBlank
        private String customerId;
        private String address;
        private BigDecimal geoLat;
        private BigDecimal geoLng;
        private String supervisorName;
        private String supervisorPhone;
        private LocalTime accessFrom;
        private LocalTime accessTo;
        private Boolean requiresInspection;
        private String specifiedPumpModelId;
        private BigDecimal maxFootprintL;
        private BigDecimal maxFootprintW;
        private BigDecimal maxChassisHeight;
        private Integer defaultHoseWorkers;
        private String zone;
    }

    @Data
    public static class SiteUpdate {
        @NotBlank
        private String name;
        private String address;
        private String supervisorName;
        private String supervisorPhone;
        private LocalTime accessFrom;
        private LocalTime accessTo;
        private Boolean requiresInspection;
        private String specifiedPumpModelId;
        private BigDecimal maxFootprintL;
        private BigDecimal maxFootprintW;
        private BigDecimal maxChassisHeight;
        private Integer defaultHoseWorkers;
        private String zone;
        private Integer version;
    }

    @Data
    public static class SiteView {
        private UUID id;
        private String siteNo;
        private String name;
        private UUID customerId;
        private String address;
        private BigDecimal geoLat;
        private BigDecimal geoLng;
        private String supervisorName;
        private String supervisorPhone;
        private LocalTime accessFrom;
        private LocalTime accessTo;
        private Boolean requiresInspection;
        private UUID specifiedPumpModelId;
        private BigDecimal maxFootprintL;
        private BigDecimal maxFootprintW;
        private BigDecimal maxChassisHeight;
        private Integer defaultHoseWorkers;
        private String zone;
        private Integer version;
    }

    @Data
    public static class BlacklistCreate {
        @NotBlank
        private String operatorId;
        private String reason;
    }

    @Data
    public static class BlacklistView {
        private UUID id;
        private UUID siteId;
        private UUID operatorId;
        private String reason;
        private OffsetDateTime addedAt;
    }

    // ---------------- 泵車 ----------------

    @Data
    public static class PumpCreate {
        @NotBlank
        private String pumpNo;
        @NotBlank
        private String modelId;
        private String plateNo;
        private String ownerType;
        private String supplierName;
        private BigDecimal rentCost;
        private BigDecimal chassisHeight;
        private LocalDate inspectionExpiry;
        private LocalDate insuranceExpiry;
        private BigDecimal odometer;
    }

    @Data
    public static class PumpUpdate {
        private String plateNo;
        private String ownerType;
        private String supplierName;
        private BigDecimal rentCost;
        private BigDecimal chassisHeight;
        private LocalDate inspectionExpiry;
        private LocalDate insuranceExpiry;
        private BigDecimal odometer;
        private Integer version;
    }

    @Data
    public static class PumpView {
        private UUID id;
        private String pumpNo;
        private UUID modelId;
        private String modelName;
        private String sizeClass;
        private String plateNo;
        private String ownerType;
        private String adminStatus;
        private LocalDate inspectionExpiry;
        private LocalDate insuranceExpiry;
        private BigDecimal chassisHeight;
        private BigDecimal modelChassisHeight;
        private BigDecimal footprintL;
        private BigDecimal footprintW;
        private Integer version;
    }

    @Data
    public static class PumpStatusRequest {
        @NotBlank
        private String to;
        private String reason;
    }

    @Data
    public static class MaintenanceCreate {
        @NotBlank
        private String pumpId;
        @NotBlank
        private String type;
        private String faultDesc;
        private OffsetDateTime plannedStart;
        private OffsetDateTime plannedEnd;
        private String vendor;
        private BigDecimal cost;
    }

    @Data
    public static class MaintenanceUpdate {
        @NotBlank
        private String status;
        private OffsetDateTime actualStart;
        private OffsetDateTime actualEnd;
        private BigDecimal cost;
        private String faultDesc;
        private Integer version;
    }

    @Data
    public static class MaintenanceView {
        private UUID id;
        private String moNo;
        private UUID pumpId;
        private String type;
        private String faultDesc;
        private OffsetDateTime plannedStart;
        private OffsetDateTime plannedEnd;
        private OffsetDateTime actualStart;
        private OffsetDateTime actualEnd;
        private String status;
        private String vendor;
        private BigDecimal cost;
    }

    // ---------------- 機手 ----------------

    @Data
    public static class OperatorCreate {
        @NotBlank
        private String name;
        @NotBlank
        private String level;
        private String phone;
        private String homeAddress;
        private BigDecimal homeGeoLat;
        private BigDecimal homeGeoLng;
        private String employment;
        private String vendorName;
    }

    @Data
    public static class OperatorUpdate {
        @NotBlank
        private String name;
        @NotBlank
        private String level;
        private String phone;
        private String homeAddress;
        private BigDecimal homeGeoLat;
        private BigDecimal homeGeoLng;
        private String employment;
        private String vendorName;
        private String status;
        private Integer version;
    }

    @Data
    public static class OperatorView {
        private UUID id;
        private String operatorNo;
        private String name;
        private String level;
        private String phone;
        private String status;
        private String employment;
        private String vendorName;
        private BigDecimal homeGeoLat;
        private BigDecimal homeGeoLng;
        private Integer version;
        private List<LicenseView> licenses;
    }

    @Data
    public static class LicenseCreate {
        @NotBlank
        private String licenseType;
        private String licenseNo;
        private LocalDate validFrom;
        private LocalDate validTo;
        private Boolean verified;
    }

    @Data
    public static class LicenseView {
        private UUID id;
        private String licenseType;
        private String licenseNo;
        private LocalDate validFrom;
        private LocalDate validTo;
        private Boolean verified;
    }
}
