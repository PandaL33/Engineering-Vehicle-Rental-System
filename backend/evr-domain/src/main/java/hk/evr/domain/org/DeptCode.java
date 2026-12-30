package hk.evr.domain.org;

import java.util.Arrays;
import java.util.Optional;

/**
 * 八个业务部门（需求 v1.2 §1.2 / 方案 §3.2 department.code）。
 *
 * <p>纯领域常量，不依赖 Spring；「财务/会计」合并为 FIN，两岗位用 app_user.position 区分（A-11）。
 */
public enum DeptCode {

    SALES("SALES", "營業部"),
    OPS("OPS", "營運部"),
    TOW("TOW", "拖車部"),
    BLD("BLD", "大樓部"),
    HOSE("HOSE", "散喉部"),
    WH("WH", "倉庫維修部"),
    FIN("FIN", "財務會計部"),
    MGMT("MGMT", "管理層");

    private final String code;
    private final String labelZhHant;

    DeptCode(String code, String labelZhHant) {
        this.code = code;
        this.labelZhHant = labelZhHant;
    }

    public String code() {
        return code;
    }

    public String labelZhHant() {
        return labelZhHant;
    }

    public static Optional<DeptCode> of(String code) {
        return Arrays.stream(values()).filter(d -> d.code.equals(code)).findFirst();
    }
}
