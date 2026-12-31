package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.ShortageAlertRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 泵車缺口（§3.12：需求行 vs 当日可用台数，幂等落库）。 */
@Mapper
@DataScope(resource = Resource.SHORTAGE_ALERT, perm = PermCode.ALERT_READ)
public interface ShortageMapper {

    /**
     * 单日需求与可用台数，口径严格按方案 §3.12：
     * 需求 = 未取消需求行（{@code r.status <> 'CANCELLED'}）+ 订单未终结；
     * 可用 = 当日该型号「未停用」（{@code admin_status <> 'DISABLED'}）且该香港日无未释放占用的台数。
     */
    @NoDataScope("缺口聚合为全公司口径（alert:read 固定 ALL）")
    @Select("SELECT r.pump_model_id, pm.name AS pump_model_name,"
            + " sum(r.pump_qty)::int AS demand_qty,"
            + " (SELECT count(*) FROM pump p WHERE p.admin_status <> 'DISABLED' AND p.model_id = r.pump_model_id"
            + "   AND NOT EXISTS (SELECT 1 FROM resource_booking b WHERE b.resource_type = 'PUMP'"
            + "     AND b.resource_id = p.id AND b.status <> 'RELEASED'"
            + "     AND b.occupied && CAST(#{day} AS tstzrange)))::int AS avail_qty,"
            + " array_to_string(array_agg(DISTINCT o.order_no), ',') AS order_nos"
            + " FROM order_requirement r JOIN rental_order o ON o.id = r.order_id"
            + " JOIN pump_model pm ON pm.id = r.pump_model_id"
            + " WHERE r.work_date = #{workDate} AND r.status <> 'CANCELLED'"
            + " AND o.status NOT IN ('CANCELLED', 'VOID', 'CLOSED')"
            + " GROUP BY r.pump_model_id, pm.name ORDER BY pm.name")
    List<ShortageAlertRow> computeGap(@Param("workDate") LocalDate workDate, @Param("day") String dayRange);

    /** 缺口归零自愈：需求消失/改期/取消后删掉当日该型号的旧告警。 */
    @NoDataScope("缺口告警為全公司聚合結果，無部門維度")
    @Delete("DELETE FROM shortage_alert WHERE work_date = #{workDate} AND pump_model_id = #{pumpModelId}")
    int deleteByDayAndModel(@Param("workDate") LocalDate workDate, @Param("pumpModelId") UUID pumpModelId);

    /** 当日已无任何缺口（订单取消/改期）时清空全部告警。 */
    @NoDataScope("缺口告警為全公司聚合結果，無部門維度")
    @Delete("DELETE FROM shortage_alert WHERE work_date = #{workDate}")
    int deleteByDay(@Param("workDate") LocalDate workDate);

    /** 不再有需求（订单取消/改期）的型号，当日告警一并清除。 */
    @NoDataScope("缺口告警為全公司聚合結果，無部門維度")
    @Delete("<script>DELETE FROM shortage_alert WHERE work_date = #{workDate} AND pump_model_id NOT IN"
            + "<foreach collection=\"keepIds\" item=\"id\" open=\"(\" separator=\",\" close=\")\">#{id}</foreach>"
            + "</script>")
    int deleteByDayExcept(@Param("workDate") LocalDate workDate, @Param("keepIds") List<UUID> keepIds);

    @Insert("INSERT INTO shortage_alert (id, work_date, pump_model_id, demand_qty, avail_qty, gap, order_nos,"
            + " level, created_at, updated_at) VALUES (#{a.id}, #{a.workDate}, #{a.pumpModelId},"
            + " #{a.demandQty}, #{a.availQty}, #{a.gap}, string_to_array(#{a.orderNos}, ','), #{a.level},"
            + " now(), now())"
            + " ON CONFLICT (work_date, pump_model_id) DO UPDATE SET demand_qty = EXCLUDED.demand_qty,"
            + " avail_qty = EXCLUDED.avail_qty, gap = EXCLUDED.gap, order_nos = EXCLUDED.order_nos,"
            + " level = EXCLUDED.level, updated_at = now()")
    int upsert(@Param("a") ShortageAlertRow row);

    @DataScope(resource = Resource.SHORTAGE_ALERT, perm = PermCode.ALERT_READ, alias = "s")
    @Select("SELECT s.id, s.work_date, s.pump_model_id, s.demand_qty, s.avail_qty, s.gap, s.level,"
            + " array_to_string(s.order_nos, ',') AS order_nos, pm.name AS pump_model_name"
            + " FROM shortage_alert s LEFT JOIN pump_model pm ON pm.id = s.pump_model_id"
            + " WHERE s.gap > 0 AND s.work_date >= #{from} ORDER BY s.work_date, pm.name")
    List<ShortageAlertRow> pendingAlerts(@Param("from") LocalDate from);
}
