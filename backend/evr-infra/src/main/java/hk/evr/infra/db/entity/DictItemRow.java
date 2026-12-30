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

/** 字典项（方案 §3.3 dict_item）。 */
@Getter
@Setter
@TableName("dict_item")
public class DictItemRow implements ScopeVisible {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String type;
    private String code;
    private String labelZhHant;
    private Integer sort;
    private Boolean isActive;
    private String remark;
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
        return Resource.DICT_ITEM;
    }

    @Override
    public boolean visibleTo(ScopeContext ctx, ScopeType scope) {
        // 全局字典不含业务数据，任何已登入用户可读
        return true;
    }
}
