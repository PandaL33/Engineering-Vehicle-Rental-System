package hk.evr.infra.mapper;

import hk.evr.common.scope.NoDataScope;
import hk.evr.infra.db.entity.CustomerPriceAgreementRow;
import hk.evr.infra.db.entity.MaterialRow;
import hk.evr.infra.db.entity.PricingRuleRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 材料主数据 / 计价规则 / 客户协议价（§3.7）。
 *
 * <p>三者都是**全局主数据**（无部门归属列），由业务服务在已校验订单可见性后读取，
 * 因此显式豁免数据范围而不是伪造一个不存在的部门列。
 */
@Mapper
@NoDataScope("材料/計價規則/協議價為全局主數據，調用方已校驗訂單可見性")
public interface MaterialMapper {

    @Select("SELECT * FROM material WHERE is_active ORDER BY code")
    List<MaterialRow> activeMaterials();

    @Select("SELECT * FROM material WHERE id = #{id}")
    MaterialRow materialById(@Param("id") UUID id);

    @Select("SELECT * FROM material ORDER BY code")
    List<MaterialRow> allMaterials();

    /** 当前生效的计价规则（按 code 取生效区间覆盖指定日期的最新一条）。 */
    @Select("SELECT * FROM pricing_rule WHERE code = #{code}"
            + " AND effective_from <= #{date} AND (effective_to IS NULL OR effective_to >= #{date})"
            + " ORDER BY effective_from DESC LIMIT 1")
    PricingRuleRow currentRule(@Param("code") String code, @Param("date") LocalDate date);

    /** 客户协议价：型号/材料为空表示不限；命中生效区间最新的那条。 */
    @Select("SELECT * FROM customer_price_agreement WHERE customer_id = #{customerId}"
            + " AND item_type = #{itemType}"
            + " AND (#{pumpModelId,jdbcType=OTHER}::uuid IS NULL"
            + "   OR pump_model_id = #{pumpModelId,jdbcType=OTHER}::uuid)"
            + " AND (#{materialId,jdbcType=OTHER}::uuid IS NULL"
            + "   OR material_id = #{materialId,jdbcType=OTHER}::uuid)"
            + " AND effective_from <= #{date} AND (effective_to IS NULL OR effective_to >= #{date})"
            + " ORDER BY effective_from DESC LIMIT 1")
    CustomerPriceAgreementRow agreement(@Param("customerId") UUID customerId,
                                        @Param("itemType") String itemType,
                                        @Param("pumpModelId") UUID pumpModelId,
                                        @Param("materialId") UUID materialId,
                                        @Param("date") LocalDate date);

    @Select("SELECT count(*) FROM pricing_rule WHERE code = #{code}")
    int countRules(@Param("code") String code);
}
