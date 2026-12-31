package hk.evr.infra.mapper;

import hk.evr.common.scope.NoDataScope;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 业务编号序列（F-203 / A-17）：原子取号，事务内唯一。 */
@Mapper
@NoDataScope("编号序列为系统内部资源，不承载可浏览业务数据")
public interface NumberSequenceMapper {

    @Select("INSERT INTO number_sequence (scope, period, prefix, next_val)"
            + " VALUES (#{scope}, #{period}, #{prefix}, 2)"
            + " ON CONFLICT (scope, period) DO UPDATE SET next_val = number_sequence.next_val + 1"
            + " RETURNING next_val - 1")
    int next(@Param("scope") String scope, @Param("period") String period, @Param("prefix") String prefix);
}
