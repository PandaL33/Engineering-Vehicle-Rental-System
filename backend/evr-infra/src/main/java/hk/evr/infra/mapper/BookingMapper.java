package hk.evr.infra.mapper;

import hk.evr.common.scope.NoDataScope;
import hk.evr.infra.db.entity.ResourceBookingRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 资源占用（§3.10 单一真源）。
 *
 * <p>全部语句 {@link NoDataScope}：占用表承载的是"事实"而非可浏览业务实体，
 * 可见性一律由 assignment / rental_order 的资源范围保证；若在此再加 range 过滤，
 * 冲突检测会被 scope 削弱（越权者也能占用他人资源）。
 */
@Mapper
@NoDataScope("占用表为系统事实表，scope 由订单/派工资源保证")
public interface BookingMapper {

    @Insert("INSERT INTO resource_booking (id, resource_type, resource_id, occupied, source_type, source_id,"
            + " status, created_by) VALUES (#{id}, #{resourceType}, #{resourceId},"
            + " CAST(#{occupied} AS tstzrange), #{sourceType}, #{sourceId}, #{status}, #{createdBy})")
    int insert(ResourceBookingRow row);

    @Update("UPDATE resource_booking SET status = 'RELEASED' WHERE id = #{id} AND status <> 'RELEASED'")
    int release(@Param("id") UUID id);

    @Update("UPDATE resource_booking SET status = 'RELEASED' WHERE source_type = #{sourceType}"
            + " AND source_id = #{sourceId} AND status <> 'RELEASED'")
    int releaseBySource(@Param("sourceType") String sourceType, @Param("sourceId") UUID sourceId);

    /** 冲突明细：给 409 消息与候选的 conflict_* 字段。 */
    @Select("SELECT b.id, b.resource_type AS resource_type, b.occupied::text AS occupied,"
            + " o.order_no AS order_no, o.status AS order_status, ao.name AS operator_name,"
            + " ap.pump_no AS pump_no"
            + " FROM resource_booking b"
            + " LEFT JOIN assignment a ON a.pump_booking_id = b.id OR a.operator_booking_id = b.id"
            + " LEFT JOIN rental_order o ON o.id = a.order_id"
            + " LEFT JOIN operator ao ON ao.id = a.operator_id"
            + " LEFT JOIN pump ap ON ap.id = a.pump_id"
            + " WHERE b.resource_type = #{resourceType} AND b.resource_id = #{resourceId}"
            + " AND b.status <> 'RELEASED' AND b.occupied && CAST(#{window} AS tstzrange)"
            + " ORDER BY lower(b.occupied)")
    List<Map<String, Object>> conflicts(@Param("resourceType") String resourceType,
                                        @Param("resourceId") UUID resourceId,
                                        @Param("window") String window);

    @Select("SELECT count(*) FROM resource_booking b WHERE b.resource_type = #{resourceType}"
            + " AND b.resource_id = #{resourceId} AND b.status <> 'RELEASED'"
            + " AND b.occupied && CAST(#{window} AS tstzrange)")
    int countOverlap(@Param("resourceType") String resourceType, @Param("resourceId") UUID resourceId,
                     @Param("window") String window);

    /** 上一个占用所属地盤（M-04 转场缓冲：取"上一单地盤 → 本地盤"耗时）。 */
    @Select("SELECT o.site_id FROM resource_booking b"
            + " JOIN assignment a ON (a.pump_booking_id = b.id OR a.operator_booking_id = b.id)"
            + " JOIN rental_order o ON o.id = a.order_id"
            + " WHERE b.resource_type = #{resourceType} AND b.resource_id = #{resourceId}"
            + " AND b.status <> 'RELEASED' AND upper(b.occupied) <= CAST(#{at} AS timestamptz)"
            + " AND upper(b.occupied) >= CAST(#{at} AS timestamptz) - interval '24 hours'"
            + " ORDER BY upper(b.occupied) DESC LIMIT 1")
    UUID previousSiteId(@Param("resourceType") String resourceType, @Param("resourceId") UUID resourceId,
                        @Param("at") String at);

    /** 下一个占用所属地盤（转场缓冲：取"本地盤 → 下一单地盤"耗时）。 */
    @Select("SELECT o.site_id FROM resource_booking b"
            + " JOIN assignment a ON (a.pump_booking_id = b.id OR a.operator_booking_id = b.id)"
            + " JOIN rental_order o ON o.id = a.order_id"
            + " WHERE b.resource_type = #{resourceType} AND b.resource_id = #{resourceId}"
            + " AND b.status <> 'RELEASED' AND lower(b.occupied) >= CAST(#{at} AS timestamptz)"
            + " AND lower(b.occupied) <= CAST(#{at} AS timestamptz) + interval '24 hours'"
            + " ORDER BY lower(b.occupied) ASC LIMIT 1")
    UUID nextSiteId(@Param("resourceType") String resourceType, @Param("resourceId") UUID resourceId,
                    @Param("at") String at);

    /**
     * 邻接探测（M-04 单向取大）：取紧邻在前的那笔占用的结束时刻与其派工的 after 缓冲。
     * 返回 edge_epoch（秒）与 buffer_min；无邻接返回 null。
     */
    @Select("SELECT EXTRACT(EPOCH FROM upper(b.occupied))::bigint AS edge_epoch,"
            + " COALESCE(a.buffer_after_min, 0) AS buffer_min"
            + " FROM resource_booking b"
            + " LEFT JOIN assignment a ON (a.pump_booking_id = b.id OR a.operator_booking_id = b.id)"
            + " WHERE b.resource_type = #{resourceType} AND b.resource_id = #{resourceId}"
            + " AND b.status <> 'RELEASED' AND upper(b.occupied) <= lower(CAST(#{window} AS tstzrange))"
            + " ORDER BY upper(b.occupied) DESC LIMIT 1")
    Map<String, Object> previousAdjacent(@Param("resourceType") String resourceType,
                                         @Param("resourceId") UUID resourceId,
                                         @Param("window") String window);

    /** 紧邻在后的那笔占用的开始时刻与其派工的 before 缓冲。 */
    @Select("SELECT EXTRACT(EPOCH FROM lower(b.occupied))::bigint AS edge_epoch,"
            + " COALESCE(a.buffer_before_min, 0) AS buffer_min"
            + " FROM resource_booking b"
            + " LEFT JOIN assignment a ON (a.pump_booking_id = b.id OR a.operator_booking_id = b.id)"
            + " WHERE b.resource_type = #{resourceType} AND b.resource_id = #{resourceId}"
            + " AND b.status <> 'RELEASED' AND lower(b.occupied) >= upper(CAST(#{window} AS tstzrange))"
            + " ORDER BY lower(b.occupied) ASC LIMIT 1")
    Map<String, Object> nextAdjacent(@Param("resourceType") String resourceType,
                                     @Param("resourceId") UUID resourceId,
                                     @Param("window") String window);
}
