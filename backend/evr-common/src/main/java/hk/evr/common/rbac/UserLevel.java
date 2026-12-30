package hk.evr.common.rbac;

/** 用户层级（方案 §3.2 app_user.level）：C4 审核主体的判定依据。 */
public enum UserLevel {

    MEMBER("MEMBER"),
    DEPT_HEAD("DEPT_HEAD"),
    ADMIN("ADMIN");

    private final String dbValue;

    UserLevel(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static UserLevel fromDb(String value) {
        if (value == null) {
            throw new IllegalArgumentException("level 不可为空");
        }
        for (UserLevel l : values()) {
            if (l.dbValue.equals(value)) {
                return l;
            }
        }
        throw new IllegalArgumentException("未知的 level: " + value);
    }
}
