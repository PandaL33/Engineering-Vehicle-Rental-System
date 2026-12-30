package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import hk.evr.common.scope.Resource;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeType;
import hk.evr.common.scope.ScopeVisible;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 角色（方案 §3.2 role）。dept_code 为空表示通用角色。 */
@Getter
@Setter
@TableName("role")
public class RoleRow implements ScopeVisible {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String code;
    private String name;
    private String deptCode;
    private Boolean isSystem;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;

    @Override
    public UUID id() {
        return id;
    }

    @Override
    public Resource resource() {
        return Resource.ROLE;
    }

    @Override
    public boolean visibleTo(ScopeContext ctx, ScopeType scope) {
        switch (scope) {
            case ALL:
                return true;
            case DEPT:
            case SELF_CREATED:
                return deptCode == null || deptCode.equals(ctx.deptCode());
            default:
                return false;
        }
    }
}
