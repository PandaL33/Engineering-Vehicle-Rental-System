package hk.evr.infra.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.mapper.DepartmentMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** 部门仓储。 */
@Repository
public class DepartmentRepository extends ScopedRepository<DepartmentRow, DepartmentMapper> {

    public DepartmentRepository(DepartmentMapper mapper, AuditWriter auditWriter) {
        super(mapper, auditWriter);
    }

    @Override
    protected DepartmentRow selectRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<DepartmentRow> list(boolean activeOnly) {
        return mapper.searchDepartments(activeOnly);
    }

    public DepartmentRow get(UUID id) {
        return findVisible(id, PermCode.ORG_READ, "org.department.read");
    }

    /** 认证链路（登录回包拼装）：不参与数据范围校验。 */
    public DepartmentRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public DepartmentRow create(DepartmentRow row, UUID actor) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setIsActive(row.getIsActive() == null ? Boolean.TRUE : row.getIsActive());
        row.setSort(row.getSort() == null ? 0 : row.getSort());
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        mapper.insert(row);
        return row;
    }

    public DepartmentRow update(DepartmentRow row, UUID actor) {
        row.setUpdatedBy(actor);
        int affected = mapper.updateDepartment(row);
        afterWrite(affected, row.getId(), PermCode.ORG_MANAGE, "org.department.update");
        return row;
    }

    public void setActive(UUID id, boolean active, UUID actor) {
        int affected = mapper.updateActive(id, active, actor);
        afterWrite(affected, id, PermCode.ORG_MANAGE, "org.department.active");
    }

    public boolean existsCode(String code) {
        return mapper.selectCount(new QueryWrapper<DepartmentRow>().eq("code", code)) > 0;
    }

    /** 按部门编码取（派工路由 owner_dept_id / 部门任务 dept_id 用）。 */
    public DepartmentRow findByCode(String code) {
        return mapper.selectOne(new QueryWrapper<DepartmentRow>().eq("code", code).last("LIMIT 1"));
    }

    public boolean hasActiveChildren(UUID id) {
        return mapper.countActiveChildren(id) > 0;
    }

    public boolean hasActiveUsers(UUID id) {
        return mapper.countUsers(id) > 0;
    }
}
