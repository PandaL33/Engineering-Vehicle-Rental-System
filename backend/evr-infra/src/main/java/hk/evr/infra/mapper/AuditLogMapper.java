package hk.evr.infra.mapper;

import hk.evr.common.scope.NoDataScope;
import hk.evr.infra.db.entity.AuditLogRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 审计日志 Mapper：只 INSERT（append-only，方案 §9.4）。 */
@Mapper
@NoDataScope("审计日志 append-only 写入；豁免列级/行级范围过滤，否则越权记录会因不可见而丢失")
public interface AuditLogMapper {

    int insertAudit(@Param("a") AuditLogRow row);
}
