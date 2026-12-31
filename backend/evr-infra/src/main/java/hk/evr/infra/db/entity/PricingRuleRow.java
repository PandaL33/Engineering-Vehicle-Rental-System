package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 计价规则（同一 code 时间段由 EXCLUDE 约束保证互斥）。 */
@Getter
@Setter
@TableName("pricing_rule")
public class PricingRuleRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String code;
    private BigDecimal standardHours;
    private BigDecimal overtimeMultiplier;
    private BigDecimal minChargeHours;
    private BigDecimal baseHourRate;
    private BigDecimal nightSurchargePct;
    private BigDecimal holidaySurchargePct;
    private BigDecimal towingFee;
    private BigDecimal hoseFeePerPerson;
    private String currency;
    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
