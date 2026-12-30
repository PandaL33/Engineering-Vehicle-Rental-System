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

/** 用户（方案 §3.2 app_user）。 */
@Getter
@Setter
@TableName("app_user")
public class UserRow implements ScopeVisible {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String employeeNo;
    private String name;
    private String phone;
    private String email;
    private String passwordHash;
    private UUID deptId;
    private String position;
    private String level;
    private UUID operatorId;
    private Boolean isExternal;
    private String status;
    private Integer failedLoginCount;
    private OffsetDateTime lockedUntil;
    private OffsetDateTime lastLoginAt;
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
        return Resource.USER;
    }

    @Override
    public boolean visibleTo(ScopeContext ctx, ScopeType scope) {
        switch (scope) {
            case ALL:
                return true;
            case DEPT:
                return deptId != null && deptId.equals(ctx.deptId());
            case SELF_CREATED:
            case SELF_OPERATOR:
                return id != null && id.equals(ctx.userId());
            default:
                return false;
        }
    }
}
