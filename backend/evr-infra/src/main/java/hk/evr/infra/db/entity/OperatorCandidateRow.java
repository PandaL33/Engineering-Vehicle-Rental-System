package hk.evr.infra.db.entity;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** 機手候选查询投影（H-01～H-05 + S-01 熟练度）。 */
@Getter
@Setter
public class OperatorCandidateRow {

    private UUID id;
    private String operatorNo;
    private String name;
    private String level;
    private String phone;
    private String employment;
    private String status;
    private BigDecimal homeGeoLat;
    private BigDecimal homeGeoLng;
    private BigDecimal skillScore;
    private LocalDate latestLicenseExpiry;
    private Integer licenseCount;

    private Boolean okH01Level;
    private Boolean okH02Blacklist;
    private Boolean okH03License;
    private Boolean okH04Time;
    private Boolean okH05Status;
    /** 原始时间窗是否被真实重叠；GAP 由 requiredGapMin 与 actualGapMin 判定。 */
    private Boolean rawOverlap;
    private String conflictType;
    private Integer requiredGapMin;
    private BigDecimal actualGapMin;
}
