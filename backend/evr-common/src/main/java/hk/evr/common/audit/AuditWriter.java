package hk.evr.common.audit;

/**
 * 越权/敏感操作留痕（方案 §5.3 P-08：403 同时写 audit_log(result='DENIED')）。
 *
 * <p>接口放在 common，实现在 infra（append-only 插入，不参与数据范围过滤）。
 */
public interface AuditWriter {

    /**
     * 写一条 DENIED 记录。
     *
     * @param action     动作描述，如 {@code org.user.update}
     * @param objectType 对象类型（表名或资源名）
     * @param objectId   对象主键，可空
     */
    void denied(String action, String objectType, String objectId);

    /** 普通成功留痕（如管理者查看）。 */
    void ok(String action, String objectType, String objectId);
}
