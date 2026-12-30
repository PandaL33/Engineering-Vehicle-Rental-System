package hk.evr.app.service;

import hk.evr.app.api.dto.UserDtos;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.auth.PasswordHasher;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.errors.FieldDetail;
import hk.evr.common.rbac.UserLevel;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.RoleRow;
import hk.evr.infra.db.entity.UserRow;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.DictItemRepository;
import hk.evr.infra.repository.RoleRepository;
import hk.evr.infra.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 用户管理（F-1601）：唯一部门、岗位校验、角色授予、启停。 */
@Service
public class UserService {

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final RoleRepository roleRepository;
    private final DictItemRepository dictItemRepository;
    private final PasswordHasher passwordHasher;
    private final AuditWriter auditWriter;

    public UserService(UserRepository userRepository, DepartmentRepository departmentRepository,
                       RoleRepository roleRepository, DictItemRepository dictItemRepository,
                       PasswordHasher passwordHasher, AuditWriter auditWriter) {
        this.userRepository = userRepository;
        this.departmentRepository = departmentRepository;
        this.roleRepository = roleRepository;
        this.dictItemRepository = dictItemRepository;
        this.passwordHasher = passwordHasher;
        this.auditWriter = auditWriter;
    }

    public List<UserDtos.View> list(UUID deptId, String q, String status, String level, int page, int pageSize) {
        Map<UUID, DepartmentRow> depts = deptMap();
        List<UserDtos.View> views = new ArrayList<>();
        for (UserRow row : userRepository.search(deptId, q, status, level, page, pageSize)) {
            views.add(toView(row, depts));
        }
        return views;
    }

    public long count(UUID deptId, String q, String status, String level) {
        return userRepository.count(deptId, q, status, level);
    }

    public UserDtos.View get(UUID id) {
        return toView(userRepository.get(id), deptMap());
    }

    @Transactional
    public UserDtos.View create(UserDtos.CreateRequest request) {
        UUID deptId = parseUuid(request.getDeptId(), "deptId");
        DepartmentRow dept = departmentRepository.get(deptId);
        if (!Boolean.TRUE.equals(dept.getIsActive())) {
            throw new BizException(ErrorCode.BIZ_422_UNKNOWN_DEPARTMENT, "所屬部門已停用");
        }
        String level = normaliseLevel(request.getLevel());
        assertAdminInMgmt(level, dept);
        assertPosition(request.getPosition());
        if (userRepository.existsEmployeeNo(request.getEmployeeNo(), null)) {
            throw new BizException(ErrorCode.BIZ_409_DUPLICATE, "工號已存在",
                    List.of(new FieldDetail("employeeNo", request.getEmployeeNo())));
        }
        if (userRepository.existsPhone(request.getPhone(), null)) {
            throw new BizException(ErrorCode.BIZ_409_DUPLICATE, "手機號已存在",
                    List.of(new FieldDetail("phone", request.getPhone())));
        }
        List<UUID> roleIds = validateRoles(request.getRoleIds());

        UserRow row = new UserRow();
        row.setEmployeeNo(request.getEmployeeNo().trim());
        row.setName(request.getName().trim());
        row.setPhone(request.getPhone().trim());
        row.setEmail(request.getEmail());
        row.setPasswordHash(passwordHasher.hash(request.getPassword()));
        row.setDeptId(deptId);
        row.setPosition(request.getPosition());
        row.setLevel(level);
        row.setIsExternal(Boolean.TRUE.equals(request.getIsExternal()));
        row.setStatus("ACTIVE");
        UUID actor = ScopeContextHolder.require().userId();
        UserRow created = userRepository.create(row, actor);
        userRepository.replaceRoles(created.getId(), roleIds, actor);
        auditWriter.ok("org.user.create", "app_user", created.getId().toString());
        return toView(created, deptMap());
    }

    @Transactional
    public UserDtos.View update(UUID id, UserDtos.UpdateRequest request) {
        UserRow row = userRepository.get(id);
        UUID deptId = parseUuid(request.getDeptId(), "deptId");
        DepartmentRow dept = departmentRepository.get(deptId);
        String level = normaliseLevel(request.getLevel());
        assertAdminInMgmt(level, dept);
        assertPosition(request.getPosition());
        if (userRepository.existsPhone(request.getPhone(), id)) {
            throw new BizException(ErrorCode.BIZ_409_DUPLICATE, "手機號已存在",
                    List.of(new FieldDetail("phone", request.getPhone())));
        }
        String status = request.getStatus() == null ? row.getStatus() : request.getStatus();
        if (!List.of("ACTIVE", "DISABLED", "LOCKED").contains(status)) {
            throw new BizException(ErrorCode.BIZ_422_VALIDATION, "未知的帳號狀態",
                    List.of(new FieldDetail("status", status)));
        }
        ScopeContext ctx = ScopeContextHolder.require();
        if (id.equals(ctx.userId()) && !"ACTIVE".equals(status)) {
            throw new BizException(ErrorCode.BIZ_422_VALIDATION, "不可停用/鎖定自己的帳號",
                    List.of(new FieldDetail("status", status)));
        }
        row.setName(request.getName().trim());
        row.setPhone(request.getPhone().trim());
        row.setEmail(request.getEmail());
        row.setDeptId(deptId);
        row.setPosition(request.getPosition());
        row.setLevel(level);
        row.setStatus(status);
        row.setIsExternal(request.getIsExternal() == null ? row.getIsExternal() : request.getIsExternal());
        row.setVersion(request.getVersion());
        UserRow updated = userRepository.update(row, ctx.userId());
        auditWriter.ok("org.user.update", "app_user", id.toString());
        return toView(updated, deptMap());
    }

    @Transactional
    public UserDtos.View assignRoles(UUID id, UserDtos.AssignRolesRequest request) {
        userRepository.get(id);
        List<UUID> roleIds = validateRoles(request.getRoleIds());
        UUID actor = ScopeContextHolder.require().userId();
        userRepository.replaceRoles(id, roleIds, actor);
        auditWriter.ok("org.user.assign-roles", "app_user", id.toString());
        return toView(userRepository.get(id), deptMap());
    }

    @Transactional
    public void resetPassword(UUID id, UserDtos.ResetPasswordRequest request) {
        userRepository.get(id);
        userRepository.updatePassword(id, passwordHasher.hash(request.getNewPassword()),
                ScopeContextHolder.require().userId());
        auditWriter.ok("org.user.reset-password", "app_user", id.toString());
    }

    private void assertAdminInMgmt(String level, DepartmentRow dept) {
        if (UserLevel.ADMIN.dbValue().equals(level) && !"MGMT".equals(dept.getCode())) {
            throw new BizException(ErrorCode.BIZ_422_ADMIN_MUST_BE_MGMT);
        }
    }

    private String normaliseLevel(String level) {
        if (level == null || level.isBlank()) {
            return UserLevel.MEMBER.dbValue();
        }
        try {
            return UserLevel.fromDb(level).dbValue();
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.BIZ_422_VALIDATION, "未知的層級",
                    List.of(new FieldDetail("level", level)));
        }
    }

    private void assertPosition(String position) {
        if (position == null || position.isBlank()) {
            return;
        }
        if (!dictItemRepository.existsActiveCode("POSITION", position)) {
            throw new BizException(ErrorCode.BIZ_422_UNKNOWN_POSITION, "未知的崗位：" + position,
                    List.of(new FieldDetail("position", position)));
        }
    }

    private List<UUID> validateRoles(List<String> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return new ArrayList<>();
        }
        Map<UUID, RoleRow> roles = new HashMap<>();
        for (RoleRow role : roleRepository.list(null)) {
            roles.put(role.getId(), role);
        }
        Set<UUID> unique = new LinkedHashSet<>();
        for (String raw : roleIds) {
            UUID roleId = parseUuid(raw, "roleIds");
            if (!roles.containsKey(roleId)) {
                throw new BizException(ErrorCode.BIZ_422_VALIDATION, "角色不存在",
                        List.of(new FieldDetail("roleIds", raw)));
            }
            unique.add(roleId);
        }
        return new ArrayList<>(unique);
    }

    private Map<UUID, DepartmentRow> deptMap() {
        Map<UUID, DepartmentRow> map = new HashMap<>();
        for (DepartmentRow dept : departmentRepository.list(false)) {
            map.put(dept.getId(), dept);
        }
        return map;
    }

    private UserDtos.View toView(UserRow row, Map<UUID, DepartmentRow> depts) {
        UserDtos.View view = new UserDtos.View();
        view.setId(row.getId().toString());
        view.setEmployeeNo(row.getEmployeeNo());
        view.setName(row.getName());
        view.setPhone(row.getPhone());
        view.setEmail(row.getEmail());
        view.setDeptId(String.valueOf(row.getDeptId()));
        DepartmentRow dept = depts.get(row.getDeptId());
        if (dept != null) {
            view.setDeptCode(dept.getCode());
            view.setDeptName(dept.getName());
        }
        view.setPosition(row.getPosition());
        view.setLevel(row.getLevel());
        view.setStatus(row.getStatus());
        view.setIsExternal(row.getIsExternal());
        view.setOperatorId(row.getOperatorId() == null ? null : row.getOperatorId().toString());
        view.setLastLoginAt(row.getLastLoginAt());
        view.setVersion(row.getVersion());
        List<String> roleIds = new ArrayList<>();
        userRepository.roleIds(row.getId()).forEach(roleId -> roleIds.add(roleId.toString()));
        view.setRoleIds(roleIds);
        view.setRoleCodes(userRepository.roleCodes(row.getId()));
        return view;
    }

    private UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BizException(ErrorCode.BIZ_422_VALIDATION, field + " 格式不正確",
                    List.of(new FieldDetail(field, "需為 UUID")));
        }
    }
}
