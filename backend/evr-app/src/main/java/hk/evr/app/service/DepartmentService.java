package hk.evr.app.service;

import hk.evr.app.api.dto.DepartmentDtos;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.repository.DepartmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 部门管理（F-1601）。 */
@Service
public class DepartmentService {

    private final DepartmentRepository departmentRepository;
    private final AuditWriter auditWriter;

    public DepartmentService(DepartmentRepository departmentRepository, AuditWriter auditWriter) {
        this.departmentRepository = departmentRepository;
        this.auditWriter = auditWriter;
    }

    public List<DepartmentDtos.View> list(boolean activeOnly) {
        List<DepartmentDtos.View> views = new ArrayList<>();
        for (DepartmentRow row : departmentRepository.list(activeOnly)) {
            views.add(toView(row));
        }
        return views;
    }

    @Transactional
    public DepartmentDtos.View create(DepartmentDtos.CreateRequest request) {
        if (departmentRepository.existsCode(request.getCode())) {
            throw new BizException(ErrorCode.BIZ_409_DUPLICATE, "部門代碼已存在",
                    List.of(new hk.evr.common.errors.FieldDetail("code", request.getCode())));
        }
        UUID parentId = parseUuid(request.getParentId(), "parentId");
        if (parentId != null) {
            departmentRepository.get(parentId);
        }
        DepartmentRow row = new DepartmentRow();
        row.setCode(request.getCode());
        row.setName(request.getName());
        row.setNameEn(request.getNameEn());
        row.setParentId(parentId);
        row.setSort(request.getSort());
        UUID actor = ScopeContextHolder.require().userId();
        DepartmentRow created = departmentRepository.create(row, actor);
        auditWriter.ok("org.department.create", "department", created.getId().toString());
        return toView(created);
    }

    @Transactional
    public DepartmentDtos.View update(UUID id, DepartmentDtos.UpdateRequest request) {
        DepartmentRow row = departmentRepository.get(id);
        UUID parentId = parseUuid(request.getParentId(), "parentId");
        if (parentId != null) {
            assertNoCycle(id, parentId);
        }
        if (Boolean.FALSE.equals(request.getIsActive()) && Boolean.TRUE.equals(row.getIsActive())) {
            if (departmentRepository.hasActiveChildren(id)) {
                throw new BizException(ErrorCode.BIZ_422_DEPT_MUST_BE_LEAF, "該部門仍有啟用中的下級部門");
            }
            if (departmentRepository.hasActiveUsers(id)) {
                throw new BizException(ErrorCode.BIZ_422_DEPT_MUST_BE_LEAF, "該部門仍有在職人員，請先調動");
            }
        }
        row.setName(request.getName());
        row.setNameEn(request.getNameEn());
        row.setParentId(parentId);
        row.setSort(request.getSort() == null ? row.getSort() : request.getSort());
        row.setIsActive(request.getIsActive() == null ? row.getIsActive() : request.getIsActive());
        row.setVersion(request.getVersion());
        DepartmentRow updated = departmentRepository.update(row, ScopeContextHolder.require().userId());
        auditWriter.ok("org.department.update", "department", id.toString());
        return toView(updated);
    }

    private void assertNoCycle(UUID id, UUID parentId) {
        if (id.equals(parentId)) {
            throw new BizException(ErrorCode.BIZ_422_VALIDATION, "上級部門不可為自身",
                    List.of(new hk.evr.common.errors.FieldDetail("parentId", "不可指向自身")));
        }
        Map<UUID, UUID> parents = new HashMap<>();
        for (DepartmentRow row : departmentRepository.list(false)) {
            parents.put(row.getId(), row.getParentId());
        }
        UUID cursor = parentId;
        int guard = 0;
        while (cursor != null && guard++ < 16) {
            if (cursor.equals(id)) {
                throw new BizException(ErrorCode.BIZ_422_VALIDATION, "上級部門不可為自身的下級",
                        List.of(new hk.evr.common.errors.FieldDetail("parentId", "形成環路")));
            }
            cursor = parents.get(cursor);
        }
    }

    private UUID parseUuid(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.BIZ_422_VALIDATION, field + " 格式不正確",
                    List.of(new hk.evr.common.errors.FieldDetail(field, "需為 UUID")));
        }
    }

    private DepartmentDtos.View toView(DepartmentRow row) {
        DepartmentDtos.View view = new DepartmentDtos.View();
        view.setId(row.getId().toString());
        view.setCode(row.getCode());
        view.setName(row.getName());
        view.setNameEn(row.getNameEn());
        view.setParentId(row.getParentId() == null ? null : row.getParentId().toString());
        view.setSort(row.getSort());
        view.setIsActive(row.getIsActive());
        view.setVersion(row.getVersion());
        view.setUpdatedAt(row.getUpdatedAt());
        return view;
    }
}
