package hk.evr.domain.dispatch;

/** 派工硬约束编号（需求 §3.1/§3.2/§3.3），用于候选逐项结果与错误明细。 */
public enum DispatchConstraint {

    H01("H-01", "小機手不可開大機"),
    H02("H-02", "地盤黑名單"),
    H03("H-03", "證件缺失或過期"),
    H04("H-04", "機手時段衝突"),
    H05("H-05", "機手狀態不可派"),
    V01("V-01", "泵車停用/維修鎖定"),
    V02("V-02", "泵車時段衝突"),
    V03("V-03", "型號與地盤指定不符"),
    V04("V-04", "佔地面積超出地盤限制"),
    V05("V-05", "底盤高度超出地盤限制"),
    V06("V-06", "驗機證件過期"),
    X06("X-06", "拖車時間晚於作業開始"),
    X07("X-07", "駁喉工人數不足"),
    X08("X-08", "與維修計劃重疊"),
    X09("X-09", "同一需求行重複派車");

    private final String code;
    private final String label;

    DispatchConstraint(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }
}
