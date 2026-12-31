package hk.evr.app.service;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.mapper.UserMapper;
import hk.evr.infra.repository.DepartmentRepository;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * 审批人解析（T-09 / R-7）：单审节点按 node 的 role 解析，不依赖部门列表；
 * 负责人缺位时直接暴露配置问题（BIZ_422），不静默降级给任意人。
 */
@Service
public class ApproverResolver {

    private final DepartmentRepository departmentRepository;
    private final UserMapper userMapper;

    public ApproverResolver(DepartmentRepository departmentRepository, UserMapper userMapper) {
        this.departmentRepository = departmentRepository;
        this.userMapper = userMapper;
    }

    public UUID resolve(String role, String deptCode) {
        DepartmentRow dept = departmentRepository.findByCode(deptCode);
        if (dept == null) {
            throw new BizException(ErrorCode.BIZ_422_UNKNOWN_DEPARTMENT, "缺少部門配置：" + deptCode);
        }
        UUID assignee = userMapper.findActiveByDeptAndLevel(dept.getId(), role);
        if (assignee == null) {
            throw BizException.of(ErrorCode.BIZ_422_NO_APPROVER_RESOLVED, "approver",
                    "部門 " + deptCode + " 未配置現職審批人（level=" + role + "）");
        }
        return assignee;
    }
}
