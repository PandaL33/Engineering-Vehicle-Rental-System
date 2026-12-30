package hk.evr.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import hk.evr.app.api.dto.RoleDtos;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.errors.FieldDetail;
import hk.evr.common.rbac.PermissionCatalog;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.scope.ScopeType;
import hk.evr.infra.db.entity.RolePermissionRow;
import hk.evr.infra.db.entity.RoleRow;
import hk.evr.infra.repository.RoleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 角色权限配置（F-1602）：权限码 + 数据范围，按服务端目录校验。 */
@Service
public class RoleService {

    private final RoleRepository roleRepository;
    private final ObjectMapper objectMapper;
    private final AuditWriter auditWriter;

    public RoleService(RoleRepository roleRepository, ObjectMapper objectMapper, AuditWriter auditWriter) {
        this.roleRepository = roleRepository;
        this.objectMapper = objectMapper;
        this.auditWriter = auditWriter;
    }

    public List<RoleDtos.View> list() {
        List<RoleDtos.View> views = new ArrayList<>();
        for (RoleRow row : roleRepository.list(null)) {
            RoleDtos.View view = new RoleDtos.View();
            view.setId(row.getId().toString());
            view.setCode(row.getCode());
            view.setName(row.getName());
            view.setDeptCode(row.getDeptCode());
            view.setIsSystem(row.getIsSystem());
            view.setPermissionCount(roleRepository.countPermissions(row.getId()));
            view.setUserCount(roleRepository.countUsers(row.getId()));
            view.setVersion(row.getVersion());
            views.add(view);
        }
        return views;
    }

    public List<RoleDtos.PermissionView> permissions(UUID roleId) {
        roleRepository.get(roleId);
        List<RoleDtos.PermissionView> views = new ArrayList<>();
        for (RolePermissionRow row : roleRepository.permissions(roleId)) {
            RoleDtos.PermissionView view = new RoleDtos.PermissionView();
            view.setPermCode(row.getPermCode());
            view.setScope(row.getScope());
            view.setFieldPolicy(row.getFieldPolicy());
            views.add(view);
        }
        return views;
    }

    @Transactional
    public List<RoleDtos.PermissionView> updatePermissions(UUID roleId, RoleDtos.UpdatePermissionsRequest request) {
        roleRepository.get(roleId);
        Map<String, RolePermissionRow> byCode = new LinkedHashMap<>();
        for (RoleDtos.PermissionItem item : request.getPermissions()) {
            String code = item.getPermCode().trim();
            ScopeType scope = ScopeType.fromDb(item.getScope());
            if (!PermissionCatalog.exists(code)) {
                throw new BizException(ErrorCode.BIZ_422_UNKNOWN_PERMISSION, "未知的權限碼：" + code,
                        List.of(new FieldDetail("permCode", code)));
            }
            if (scope == null) {
                throw new BizException(ErrorCode.BIZ_422_UNKNOWN_SCOPE, "未知的數據範圍：" + item.getScope(),
                        List.of(new FieldDetail("scope", item.getScope())));
            }
            if (!PermissionCatalog.isScopeAllowed(code, scope)) {
                throw new BizException(ErrorCode.BIZ_422_UNKNOWN_SCOPE,
                        "權限碼 " + code + " 不支援範圍 " + scope.dbValue(),
                        List.of(new FieldDetail("scope", scope.dbValue())));
            }
            RolePermissionRow row = new RolePermissionRow();
            row.setPermCode(code);
            row.setScope(scope.dbValue());
            row.setFieldPolicy(normalisePolicy(item.getFieldPolicy()));
            byCode.put(code, row);
        }
        roleRepository.replacePermissions(roleId, new ArrayList<>(byCode.values()),
                ScopeContextHolder.require().userId());
        auditWriter.ok("org.role.permissions", "role", roleId.toString());
        return permissions(roleId);
    }

    public List<RoleDtos.CatalogView> catalog() {
        List<RoleDtos.CatalogView> views = new ArrayList<>();
        for (PermissionCatalog.Entry entry : PermissionCatalog.entries()) {
            RoleDtos.CatalogView view = new RoleDtos.CatalogView();
            view.setCode(entry.code());
            view.setModule(entry.module());
            view.setLabel(entry.label());
            entry.allowedScopes().forEach(scope -> view.getAllowedScopes().add(scope.dbValue()));
            views.add(view);
        }
        return views;
    }

    private String normalisePolicy(String raw) {
        if (raw == null || raw.isBlank()) {
            return "{}";
        }
        try {
            objectMapper.readTree(raw);
            return raw;
        } catch (Exception e) {
            throw new BizException(ErrorCode.BIZ_422_VALIDATION, "fieldPolicy 需為合法 JSON",
                    List.of(new FieldDetail("fieldPolicy", "JSON 解析失敗")));
        }
    }
}
