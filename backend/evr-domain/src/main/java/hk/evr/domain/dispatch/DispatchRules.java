package hk.evr.domain.dispatch;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 派工硬约束的纯判定（需求 §3.1 H-01/H-03/H-05、§3.2 V-01/V-03/V-04/V-05/V-06）。
 *
 * <p>只做"事实 → 是否通过"的判定，不查库、不抛异常，便于单测穷举；
 * 候选排序（S-01～S-05）另见评分逻辑，硬约束失败即不可派，与排序无关。
 */
public final class DispatchRules {

    private DispatchRules() {
    }

    /** H-01：大機手可开大機与小機；小機手只能开小機。 */
    public static ConstraintCheck operatorLevel(String operatorLevel, String pumpSizeClass) {
        if ("SMALL".equals(operatorLevel) && "BIG".equals(pumpSizeClass)) {
            return ConstraintCheck.fail(DispatchConstraint.H01, DispatchConstraint.H01.label());
        }
        return ConstraintCheck.pass(DispatchConstraint.H01);
    }

    /** H-05：休假/停用不可派。 */
    public static ConstraintCheck operatorStatus(String status) {
        if (status == null || !"AVAILABLE".equals(status)) {
            return ConstraintCheck.fail(DispatchConstraint.H05,
                    DispatchConstraint.H05.label() + "（" + status + "）");
        }
        return ConstraintCheck.pass(DispatchConstraint.H05);
    }

    /**
     * H-03：地盤要求证件齐全时，必须至少一份证件且全部未过期（按派工当日校验）。
     *
     * @param required 地盤是否要求（{@code site.requires_inspection}）
     */
    public static ConstraintCheck operatorLicense(boolean required, List<LocalDate> licenseValidTo,
                                                 LocalDate workDate) {
        if (!required) {
            return ConstraintCheck.pass(DispatchConstraint.H03);
        }
        if (licenseValidTo == null || licenseValidTo.isEmpty()) {
            return ConstraintCheck.fail(DispatchConstraint.H03, "證件缺失");
        }
        for (LocalDate validTo : licenseValidTo) {
            if (validTo == null || validTo.isBefore(workDate)) {
                return ConstraintCheck.fail(DispatchConstraint.H03, "證件已於 " + validTo + " 過期");
            }
        }
        return ConstraintCheck.pass(DispatchConstraint.H03);
    }

    /** V-01：只判人工永久停用/维修锁定（时间可用性一律由 booking 判定）。 */
    public static ConstraintCheck pumpAdminStatus(String adminStatus) {
        if (!"ACTIVE".equals(adminStatus)) {
            return ConstraintCheck.fail(DispatchConstraint.V01,
                    DispatchConstraint.V01.label() + "（" + adminStatus + "）");
        }
        return ConstraintCheck.pass(DispatchConstraint.V01);
    }

    /** V-03：地盤指定型号时仅该型号可选（等效型号需产品确认，暂不外扩）。 */
    public static ConstraintCheck pumpModel(String specifiedModelId, String pumpModelId) {
        if (specifiedModelId != null && !specifiedModelId.equals(pumpModelId)) {
            return ConstraintCheck.fail(DispatchConstraint.V03, DispatchConstraint.V03.label());
        }
        return ConstraintCheck.pass(DispatchConstraint.V03);
    }

    /** V-04：泵車占地（长×宽）不得超过地盤可容纳尺寸。 */
    public static ConstraintCheck pumpFootprint(BigDecimal modelL, BigDecimal modelW,
                                                BigDecimal siteMaxL, BigDecimal siteMaxW) {
        if (siteMaxL == null || siteMaxW == null) {
            return ConstraintCheck.pass(DispatchConstraint.V04);
        }
        boolean fits = modelL != null && modelW != null
                && modelL.compareTo(siteMaxL) <= 0 && modelW.compareTo(siteMaxW) <= 0;
        return fits ? ConstraintCheck.pass(DispatchConstraint.V04)
                : ConstraintCheck.fail(DispatchConstraint.V04, DispatchConstraint.V04.label());
    }

    /** V-05：泵車底盘高度（车级优先，回落型号）不得超过地盤上限。 */
    public static ConstraintCheck pumpChassis(BigDecimal pumpChassis, BigDecimal modelChassis,
                                              BigDecimal siteMax) {
        if (siteMax == null) {
            return ConstraintCheck.pass(DispatchConstraint.V05);
        }
        BigDecimal actual = pumpChassis != null ? pumpChassis : modelChassis;
        boolean fits = actual != null && actual.compareTo(siteMax) <= 0;
        return fits ? ConstraintCheck.pass(DispatchConstraint.V05)
                : ConstraintCheck.fail(DispatchConstraint.V05, DispatchConstraint.V05.label());
    }

    /** V-06：地盤要求驗機时，驗機有效期须覆盖作业日（到期日当日有效）。 */
    public static ConstraintCheck pumpInspection(boolean required, LocalDate inspectionExpiry, LocalDate workDate) {
        if (!required) {
            return ConstraintCheck.pass(DispatchConstraint.V06);
        }
        if (inspectionExpiry == null || inspectionExpiry.isBefore(workDate)) {
            return ConstraintCheck.fail(DispatchConstraint.V06, DispatchConstraint.V06.label());
        }
        return ConstraintCheck.pass(DispatchConstraint.V06);
    }

    /** 单项失败 → 对应业务错误码（服务层用；未覆盖的组合统一 422）。 */
    public static String errorCodeFor(DispatchConstraint constraint) {
        switch (constraint) {
            case H01:
                return "BIZ_422_H01_LEVEL_MISMATCH";
            case H02:
                return "BIZ_422_H02_BLACKLIST";
            case H03:
                return "BIZ_422_H03_LICENSE_EXPIRED";
            case H05:
                return "BIZ_422_H05_OPERATOR_UNAVAILABLE";
            case V01:
                return "BIZ_422_V01_PUMP_UNAVAILABLE";
            case V03:
                return "BIZ_422_V03_MODEL_MISMATCH";
            case V04:
                return "BIZ_422_V04_FOOTPRINT_EXCEEDED";
            case V05:
                return "BIZ_422_V05_CHASSIS_EXCEEDED";
            case V06:
                return "BIZ_422_V06_INSPECTION_EXPIRED";
            case X06:
                return "BIZ_422_X06_TOW_TIME_CONFLICT";
            case X07:
                return "BIZ_422_X07_HOSE_SHORT";
            default:
                return "BIZ_422_VALIDATION";
        }
    }
}
