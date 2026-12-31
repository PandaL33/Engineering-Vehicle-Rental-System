package hk.evr.infra.repository;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.domain.billing.PricingRule;
import hk.evr.infra.db.entity.CustomerPriceAgreementRow;
import hk.evr.infra.db.entity.MaterialRow;
import hk.evr.infra.db.entity.PricingRuleRow;
import hk.evr.infra.mapper.MaterialMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 材料主数据 / 计价规则 / 客户协议价仓储（全局主数据，无数据范围）。 */
@Repository
public class MaterialRepository {

    /** 默认规则代码；多条规则并存时按生效区间取最新。 */
    public static final String DEFAULT_RULE_CODE = "STANDARD";

    private final MaterialMapper mapper;

    public MaterialRepository(MaterialMapper mapper) {
        this.mapper = mapper;
    }

    public List<MaterialRow> activeMaterials() {
        return mapper.activeMaterials();
    }

    public List<MaterialRow> allMaterials() {
        return mapper.allMaterials();
    }

    public MaterialRow material(UUID id) {
        MaterialRow row = mapper.materialById(id);
        if (row == null) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "materialId", "材料不存在：" + id);
        }
        return row;
    }

    /** 指定日期生效的计价规则；缺配置直接暴露（不静默用 0 元开单）。 */
    public PricingRule requiredRule(LocalDate date) {
        PricingRuleRow row = mapper.currentRule(DEFAULT_RULE_CODE, date);
        if (row == null) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "pricingRule",
                    "未配置 " + DEFAULT_RULE_CODE + " 計價規則（生效日 " + date + "）");
        }
        return toDomain(row);
    }

    public PricingRuleRow requiredRuleRow(LocalDate date) {
        PricingRuleRow row = mapper.currentRule(DEFAULT_RULE_CODE, date);
        if (row == null) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "pricingRule",
                    "未配置 " + DEFAULT_RULE_CODE + " 計價規則（生效日 " + date + "）");
        }
        return row;
    }

    public CustomerPriceAgreementRow agreement(UUID customerId, String itemType, UUID pumpModelId,
                                               UUID materialId, LocalDate date) {
        return mapper.agreement(customerId, itemType, pumpModelId, materialId, date);
    }

    public static PricingRule toDomain(PricingRuleRow row) {
        return new PricingRule(row.getCode(), row.getStandardHours(), row.getOvertimeMultiplier(),
                row.getMinChargeHours(), row.getBaseHourRate(), row.getNightSurchargePct(),
                row.getHolidaySurchargePct(), row.getTowingFee(), row.getHoseFeePerPerson(), row.getCurrency());
    }
}
