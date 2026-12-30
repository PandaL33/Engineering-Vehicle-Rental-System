package hk.evr.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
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
}
