package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.RolePermissionRow;
import hk.evr.infra.db.entity.RoleRow;
import hk.evr.infra.mapper.RoleMapper;
import hk.evr.infra.mapper.RolePermissionMapper;
import hk.evr.infra.mapper.UserRoleMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** 角色与角色权限仓储。 */
@Repository
public class RoleRepository extends ScopedRepository<RoleRow, RoleMapper> {

    private final RolePermissionMapper permissionMapper;
    private final UserRoleMapper userRoleMapper;

    public RoleRepository(RoleMapper mapper, RolePermissionMapper permissionMapper, UserRoleMapper userRoleMapper,
                          AuditWriter auditWriter) {
        super(mapper, auditWriter);
        this.permissionMapper = permissionMapper;
        this.userRoleMapper = userRoleMapper;
    }

    @Override
    protected RoleRow selectRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<RoleRow> list(String deptCode) {
        return mapper.searchRoles(deptCode);
    }

    public RoleRow get(UUID id) {
        return findVisible(id, PermCode.ORG_READ, "org.role.read");
    }

    public List<RolePermissionRow> permissions(UUID roleId) {
        return permissionMapper.selectByRoleId(roleId);
    }

    public void replacePermissions(UUID roleId, List<RolePermissionRow> rows, UUID actor) {
        permissionMapper.deleteByRoleId(roleId);
        for (RolePermissionRow row : rows) {
            row.setId(UuidV7.generate());
            row.setRoleId(roleId);
            row.setVersion(0);
            row.setCreatedBy(actor);
            row.setUpdatedBy(actor);
            permissionMapper.insertPermission(row);
        }
    }

    public long countPermissions(UUID roleId) {
        return permissionMapper.countByRoleId(roleId);
    }

    public long countUsers(UUID roleId) {
        return userRoleMapper.countByRole(roleId);
    }
}
