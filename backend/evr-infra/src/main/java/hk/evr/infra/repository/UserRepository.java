package hk.evr.infra.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.UserPermissionRow;
import hk.evr.infra.db.entity.UserRow;
import hk.evr.infra.mapper.UserMapper;
import hk.evr.infra.mapper.UserRoleMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** 用户仓储。 */
@Repository
public class UserRepository extends ScopedRepository<UserRow, UserMapper> {

    private final UserRoleMapper userRoleMapper;

    public UserRepository(UserMapper mapper, UserRoleMapper userRoleMapper, AuditWriter auditWriter) {
        super(mapper, auditWriter);
        this.userRoleMapper = userRoleMapper;
    }

    @Override
    protected UserRow selectRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    /** 登入链路：不参与数据范围（此时尚无上下文）。 */
    public UserRow findByLogin(String login) {
        return mapper.selectByLogin(login);
    }

    /** 认证链路（refresh / 登录后加载）：不参与数据范围。 */
    public UserRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public UserRow get(UUID id) {
        return findVisible(id, PermCode.ORG_READ, "org.user.read");
    }

    public List<UserRow> search(UUID deptId, String q, String status, String level, int page, int pageSize) {
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        int offset = Math.max(page - 1, 0) * safeSize;
        return mapper.searchUsers(deptId, emptyToNull(q), emptyToNull(status), emptyToNull(level), safeSize, offset);
    }

    public long count(UUID deptId, String q, String status, String level) {
        return mapper.countUsers(deptId, emptyToNull(q), emptyToNull(status), emptyToNull(level));
    }

    public UserRow create(UserRow row, UUID actor) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setStatus(row.getStatus() == null ? "ACTIVE" : row.getStatus());
        row.setLevel(row.getLevel() == null ? "MEMBER" : row.getLevel());
        row.setIsExternal(row.getIsExternal() == null ? Boolean.FALSE : row.getIsExternal());
        row.setFailedLoginCount(0);
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        mapper.insert(row);
        return row;
    }

    public UserRow update(UserRow row, UUID actor) {
        row.setUpdatedBy(actor);
        int affected = mapper.updateUser(row);
        afterWrite(affected, row.getId(), PermCode.ORG_MANAGE, "org.user.update");
        return row;
    }

    public void updateLoginState(UUID id, int failedCount, OffsetDateTime lockedUntil, OffsetDateTime loginAt) {
        mapper.updateLoginState(id, failedCount, lockedUntil, loginAt);
    }

    public void updatePassword(UUID id, String passwordHash, UUID actor) {
        int affected = mapper.updatePassword(id, passwordHash, actor);
        afterWrite(affected, id, PermCode.ORG_MANAGE, "org.user.reset-password");
    }

    public boolean existsEmployeeNo(String employeeNo, UUID excludeId) {
        QueryWrapper<UserRow> wrapper = new QueryWrapper<UserRow>().eq("employee_no", employeeNo);
        if (excludeId != null) {
            wrapper.ne("id", excludeId);
        }
        return mapper.selectCount(wrapper) > 0;
    }

    public boolean existsPhone(String phone, UUID excludeId) {
        QueryWrapper<UserRow> wrapper = new QueryWrapper<UserRow>().eq("phone", phone);
        if (excludeId != null) {
            wrapper.ne("id", excludeId);
        }
        return mapper.selectCount(wrapper) > 0;
    }

    public List<UUID> roleIds(UUID userId) {
        return userRoleMapper.selectRoleIdsByUser(userId);
    }

    public List<String> roleCodes(UUID userId) {
        return userRoleMapper.selectRoleCodesByUser(userId);
    }

    public List<UserPermissionRow> permissions(UUID userId) {
        return userRoleMapper.selectPermissionsByUser(userId);
    }

    public void replaceRoles(UUID userId, List<UUID> roleIds, UUID actor) {
        userRoleMapper.deleteByUser(userId);
        for (UUID roleId : roleIds) {
            userRoleMapper.insertUserRole(userId, roleId, actor);
        }
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
