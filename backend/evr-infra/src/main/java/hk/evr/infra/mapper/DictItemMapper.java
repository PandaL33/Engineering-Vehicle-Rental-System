package hk.evr.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.DictItemRow;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 字典 Mapper（全局主数据，scope 片段恒为 TRUE）。 */
@org.apache.ibatis.annotations.Mapper
@DataScope(resource = Resource.DICT_ITEM, perm = PermCode.ORG_READ)
public interface DictItemMapper extends BaseMapper<DictItemRow> {

    @DataScope(resource = Resource.DICT_ITEM, perm = PermCode.ORG_READ, alias = "i")
    List<DictItemRow> selectByType(@Param("type") String type, @Param("activeOnly") boolean activeOnly);

    /**
     * 内部计算用字典读取（如派工默认缓冲）：字典是全局主数据，不承载业务隔离，
     * 但业务角色（Operation/四部门）没有 {@code org:read}，不能因读字典而 403。
     */
    @NoDataScope("字典為全局主數據，內部計算（默認緩衝等）不經功能權限碼校驗")
    List<DictItemRow> selectByTypeInternal(@Param("type") String type);
}
