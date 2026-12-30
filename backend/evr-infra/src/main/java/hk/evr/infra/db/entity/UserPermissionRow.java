package hk.evr.infra.db.entity;

import lombok.Getter;
import lombok.Setter;

/** 查询投影：某用户经角色汇总到的一条权限（perm_code + scope + field_policy）。 */
@Getter
@Setter
public class UserPermissionRow {

    private String permCode;
    private String scope;
    private String fieldPolicy;
    private String roleCode;
}
