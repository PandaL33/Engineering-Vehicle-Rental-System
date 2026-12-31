package hk.evr.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.DepartmentRow;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.UUID;

/**
 * 部门 Mapper。
 *
 * <p>接口级 scope = {@code DEPARTMENT + org:read}（普通用户只能看本部门）；
 * 写方法用 {@code org:manage} 覆盖（仅管理者）。
 */
@org.apache.ibatis.annotations.Mapper
@DataScope(resource = Resource.DEPARTMENT, perm = PermCode.ORG_READ)
public interface DepartmentMapper extends BaseMapper<DepartmentRow> {

    @DataScope(resource = Resource.DEPARTMENT, perm = PermCode.ORG_READ, alias = "d")
    List<DepartmentRow> searchDepartments(@Param("activeOnly") boolean activeOnly);

    /** 写路径判定用：按主键取原始行（不注入 scope），由 ScopedRepository 区分 403 / 409。 */
    @hk.evr.common.scope.NoDataScope("ScopedRepository 写路径判定：先取原始行，再按 scope 决定 403 或 409")
    DepartmentRow selectRawById(@Param("id") UUID id);

    /**
     * 部門編碼 → 部門行：派工歸屬（OPS）、會簽目標部門（TOW/BLD/HOSE/WH）等路由元數據。
     * 業務角色沒有 {@code org:read}，若走 scope 會把正常派工打成 403，故豁免（只回傳路由所需行）。
     */
    @NoDataScope("部門編碼為路由元數據，業務服務（派工歸屬/會簽部門）必須可解析")
    @Select("SELECT * FROM department WHERE code = #{code} LIMIT 1")
    DepartmentRow selectByCodeRaw(@Param("code") String code);

    @DataScope(resource = Resource.DEPARTMENT, perm = PermCode.ORG_MANAGE)
    int updateDepartment(@Param("d") DepartmentRow row);

    @DataScope(resource = Resource.DEPARTMENT, perm = PermCode.ORG_MANAGE)
    int updateActive(@Param("id") UUID id, @Param("active") boolean active, @Param("updatedBy") UUID updatedBy);

    @DataScope(resource = Resource.DEPARTMENT, perm = PermCode.ORG_READ)
    int countActiveChildren(@Param("parentId") UUID parentId);

    /** 跨表计数（app_user）：与部门 scope 片段无关，避免注入 department.* 到 app_user 查询。 */
    @hk.evr.common.scope.NoDataScope("部門停用前的完整性檢查：僅返回計數，不含任何業務欄位")
    int countUsers(@Param("deptId") UUID deptId);
}
