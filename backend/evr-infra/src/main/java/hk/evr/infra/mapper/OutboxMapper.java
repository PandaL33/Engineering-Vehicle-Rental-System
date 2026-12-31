package hk.evr.infra.mapper;

import hk.evr.common.scope.NoDataScope;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.UUID;

/** Outbox（M-21：SLA 升级等副作用先落库，由投递器异步消费）。 */
@Mapper
@NoDataScope("Outbox 為系統副作用記錄，不含業務數據範圍")
public interface OutboxMapper {

    @Insert("INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, payload)"
            + " VALUES (#{id}, #{aggregateType}, #{aggregateId}, #{eventType}, CAST(#{payload} AS jsonb))")
    int insert(@Param("id") UUID id, @Param("aggregateType") String aggregateType,
               @Param("aggregateId") UUID aggregateId, @Param("eventType") String eventType,
               @Param("payload") String payload);
}
