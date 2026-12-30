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

/** 部门（方案 §3.2 department）。 */
@Getter
@Setter
@TableName("department")
public class DepartmentRow implements ScopeVisible {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String code;
    private String name;
    private String nameEn;
    private UUID parentId;
    private Integer sort;
    private Boolean isActive;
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
        return Resource.DEPARTMENT;
    }

    @Override
    public boolean visibleTo(ScopeContext ctx, ScopeType scope) {
        switch (scope) {
            case ALL:
                return true;
            case DEPT:
            case SELF_CREATED:
                return id != null && id.equals(ctx.deptId());
            default:
                return false;
        }
    }
}
