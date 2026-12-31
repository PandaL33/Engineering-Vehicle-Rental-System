package hk.evr.infra.db.entity;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 泵車候选查询投影（§3.11）：逐项 V-01～V-06 结果 + 冲突来源，一次查询返回。 */
@Getter
@Setter
public class PumpCandidateRow {

    private UUID id;
    private String pumpNo;
    private UUID modelId;
    private String modelName;
    private String sizeClass;
    private String adminStatus;
    private BigDecimal chassisHeight;
    private BigDecimal modelFootprintL;
    private BigDecimal modelFootprintW;
    private BigDecimal modelChassisHeight;
    private OffsetDateTime inspectionExpiry;

    private Boolean okV01Usable;
    private Boolean okV02Time;
    private Boolean okV03Model;
    private Boolean okV04Footprint;
    private Boolean okV05Chassis;
    private Boolean okV06Inspection;

    private OffsetDateTime nextBusyAt;
    private String conflictOrderNo;
    private String conflictWindow;
}
