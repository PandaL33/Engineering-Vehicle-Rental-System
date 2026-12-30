package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 角色权限（方案 §3.2 role_permission）：功能码 + 数据范围 + 字段策略。 */
@Getter
@Setter
@TableName("role_permission")
public class RolePermissionRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID roleId;
    private String permCode;
    private String scope;
    private String fieldPolicy;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
