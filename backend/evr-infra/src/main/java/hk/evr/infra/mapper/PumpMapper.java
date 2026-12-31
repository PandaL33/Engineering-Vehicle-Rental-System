package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.MaintenanceOrderRow;
import hk.evr.infra.db.entity.PumpCandidateRow;
import hk.evr.infra.db.entity.PumpModelRow;
import hk.evr.infra.db.entity.PumpRow;
import hk.evr.infra.db.entity.PumpStatusLogRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 泵車台账、状态、维修与候选（F-601/F-602/F-603/F-1601，§3.11 V 系列）。 */
@Mapper
@DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ)
public interface PumpMapper {

    String PUMP_WITH_MODEL = "SELECT p.*, pm.name AS model_name, pm.size_class AS size_class,"
            + " pm.footprint_l AS model_footprint_l, pm.footprint_w AS model_footprint_w,"
            + " pm.chassis_height AS model_chassis_height"
            + " FROM pump p JOIN pump_model pm ON pm.id = p.model_id ";

    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ, alias = "p")
    @Select(PUMP_WITH_MODEL + "WHERE p.id = #{id}")
    PumpRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select(PUMP_WITH_MODEL + "WHERE p.id = #{id}")
    PumpRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ, alias = "p")
    @Select("<script>" + PUMP_WITH_MODEL + "WHERE 1 = 1"
            + "<if test=\"q != null and q != ''\"> AND (p.pump_no ILIKE '%' || #{q} || '%'"
            + " OR p.plate_no ILIKE '%' || #{q} || '%')</if>"
            + "<if test=\"adminStatus != null and adminStatus != ''\"> AND p.admin_status = #{adminStatus}</if>"
            + "<if test=\"modelId != null\"> AND p.model_id = #{modelId}</if>"
            + " ORDER BY p.pump_no LIMIT #{limit} OFFSET #{offset}</script>")
    List<PumpRow> search(@Param("q") String q, @Param("adminStatus") String adminStatus,
                         @Param("modelId") UUID modelId, @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ, alias = "p")
    @Select("<script>SELECT count(*) FROM pump p WHERE 1 = 1"
            + "<if test=\"q != null and q != ''\"> AND (p.pump_no ILIKE '%' || #{q} || '%'"
            + " OR p.plate_no ILIKE '%' || #{q} || '%')</if>"
            + "<if test=\"adminStatus != null and adminStatus != ''\"> AND p.admin_status = #{adminStatus}</if>"
            + "<if test=\"modelId != null\"> AND p.model_id = #{modelId}</if></script>")
    long count(@Param("q") String q, @Param("adminStatus") String adminStatus, @Param("modelId") UUID modelId);

    /** §3.11：一次查询给出全部泵車与 V-01～V-06 逐项结果（不做 N 次往返）。 */
    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ, alias = "p")
    @Select("SELECT p.id, p.pump_no, p.model_id, pm.name AS model_name, pm.size_class AS size_class,"
            + " p.admin_status, p.chassis_height, pm.footprint_l AS model_footprint_l,"
            + " pm.footprint_w AS model_footprint_w, pm.chassis_height AS model_chassis_height,"
            + " p.inspection_expiry,"
            + " (p.admin_status = 'ACTIVE') AS ok_v01_usable,"
            + " NOT EXISTS (SELECT 1 FROM resource_booking b WHERE b.resource_type = 'PUMP'"
            + "   AND b.resource_id = p.id AND b.status <> 'RELEASED'"
            + "   AND b.occupied && CAST(#{window} AS tstzrange)) AS ok_v02_time,"
            + " (s.specified_pump_model_id IS NULL OR s.specified_pump_model_id = p.model_id) AS ok_v03_model,"
            + " (s.max_footprint_l IS NULL OR s.max_footprint_w IS NULL"
            + "   OR (pm.footprint_l <= s.max_footprint_l AND pm.footprint_w <= s.max_footprint_w)) AS ok_v04_footprint,"
            + " (s.max_chassis_height IS NULL"
            + "   OR COALESCE(p.chassis_height, pm.chassis_height) <= s.max_chassis_height) AS ok_v05_chassis,"
            + " (NOT s.requires_inspection OR (p.inspection_expiry IS NOT NULL"
            + "   AND p.inspection_expiry >= #{workDate})) AS ok_v06_inspection,"
            + " (SELECT lower(b2.occupied) FROM resource_booking b2 WHERE b2.resource_type = 'PUMP'"
            + "   AND b2.resource_id = p.id AND b2.status <> 'RELEASED'"
            + "   AND b2.occupied && CAST(#{window} AS tstzrange) ORDER BY lower(b2.occupied) LIMIT 1) AS next_busy_at,"
            + " (SELECT o.order_no FROM resource_booking b3 JOIN assignment a3 ON a3.pump_booking_id = b3.id"
            + "   JOIN rental_order o ON o.id = a3.order_id WHERE b3.resource_type = 'PUMP'"
            + "   AND b3.resource_id = p.id AND b3.status <> 'RELEASED'"
            + "   AND b3.occupied && CAST(#{window} AS tstzrange) LIMIT 1) AS conflict_order_no,"
            + " (SELECT b4.occupied::text FROM resource_booking b4 WHERE b4.resource_type = 'PUMP'"
            + "   AND b4.resource_id = p.id AND b4.status <> 'RELEASED'"
            + "   AND b4.occupied && CAST(#{window} AS tstzrange) ORDER BY lower(b4.occupied) LIMIT 1) AS conflict_window,"
            // M3 复审：实重叠（硬阻断）与缓冲不足分开，conflict_type 由服务层按 requiredGapMin 统一判定
            + " EXISTS (SELECT 1 FROM resource_booking b5 WHERE b5.resource_type = 'PUMP'"
            + "   AND b5.resource_id = p.id AND b5.status <> 'RELEASED'"
            + "   AND b5.occupied && CAST(#{rawWindow} AS tstzrange)) AS raw_overlap,"
            // M2 遗留（复审 IC-2）：需求间隔按真实口径 max(前單 after, 本單 before) 取大，不再恒为默认缓冲
            + " GREATEST("
            + "   COALESCE((SELECT a7.buffer_after_min FROM resource_booking b7"
            + "     LEFT JOIN assignment a7 ON (a7.pump_booking_id = b7.id OR a7.operator_booking_id = b7.id)"
            + "     WHERE b7.resource_type = 'PUMP' AND b7.resource_id = p.id AND b7.status <> 'RELEASED'"
            + "     AND upper(b7.occupied) <= lower(CAST(#{rawWindow} AS tstzrange))"
            + "     AND upper(b7.occupied) >= lower(CAST(#{rawWindow} AS tstzrange)) - interval '4 hours'"
            + "     ORDER BY upper(b7.occupied) DESC LIMIT 1), 0),"
            + "   COALESCE((SELECT m7.minutes FROM resource_booking b7"
            + "     JOIN assignment a7 ON (a7.pump_booking_id = b7.id OR a7.operator_booking_id = b7.id)"
            + "     JOIN rental_order o7 ON o7.id = a7.order_id"
            + "     JOIN site_transfer_matrix m7 ON m7.from_site_id = o7.site_id AND m7.to_site_id = #{siteId}"
            + "     WHERE b7.resource_type = 'PUMP' AND b7.resource_id = p.id AND b7.status <> 'RELEASED'"
            + "     AND upper(b7.occupied) <= lower(CAST(#{rawWindow} AS tstzrange))"
            + "     AND upper(b7.occupied) >= lower(CAST(#{rawWindow} AS tstzrange)) - interval '4 hours'"
            + "     ORDER BY upper(b7.occupied) DESC LIMIT 1), 0),"
            + "   COALESCE((SELECT a8.buffer_before_min FROM resource_booking b8"
            + "     LEFT JOIN assignment a8 ON (a8.pump_booking_id = b8.id OR a8.operator_booking_id = b8.id)"
            + "     WHERE b8.resource_type = 'PUMP' AND b8.resource_id = p.id AND b8.status <> 'RELEASED'"
            + "     AND lower(b8.occupied) >= upper(CAST(#{rawWindow} AS tstzrange))"
            + "     AND lower(b8.occupied) <= upper(CAST(#{rawWindow} AS tstzrange)) + interval '4 hours'"
            + "     ORDER BY lower(b8.occupied) ASC LIMIT 1), 0),"
            + "   #{bufferMin}) AS required_gap_min,"
            // M3 复审：实际间隔取最近邻接（前后两侧取小），不再只在缓冲窗口内找邻接
            + " (SELECT min(CASE WHEN upper(b6.occupied) <= lower(CAST(#{rawWindow} AS tstzrange))"
            + "     THEN EXTRACT(EPOCH FROM (lower(CAST(#{rawWindow} AS tstzrange)) - upper(b6.occupied))) / 60"
            + "     ELSE EXTRACT(EPOCH FROM (lower(b6.occupied) - upper(CAST(#{rawWindow} AS tstzrange)))) / 60 END)"
            + "   FROM resource_booking b6 WHERE b6.resource_type = 'PUMP' AND b6.resource_id = p.id"
            + "   AND b6.status <> 'RELEASED' AND NOT (b6.occupied && CAST(#{rawWindow} AS tstzrange))"
            + "   AND (upper(b6.occupied) <= lower(CAST(#{rawWindow} AS tstzrange))"
            + "     OR lower(b6.occupied) >= upper(CAST(#{rawWindow} AS tstzrange)))) AS actual_gap_min"
            + " FROM pump p JOIN pump_model pm ON pm.id = p.model_id CROSS JOIN site s"
            + " WHERE s.id = #{siteId} ORDER BY p.pump_no")
    List<PumpCandidateRow> candidates(@Param("siteId") UUID siteId, @Param("workDate") LocalDate workDate,
                                      @Param("window") String window, @Param("rawWindow") String rawWindow,
                                      @Param("bufferMin") int bufferMin);

    @Insert("INSERT INTO pump (id, pump_no, model_id, plate_no, owner_type, supplier_name, rent_cost,"
            + " admin_status, odometer, chassis_height, inspection_expiry, insurance_expiry, dept_id,"
            + " created_by, updated_by) VALUES (#{id}, #{pumpNo}, #{modelId}, #{plateNo}, #{ownerType},"
            + " #{supplierName}, #{rentCost}, #{adminStatus}, #{odometer}, #{chassisHeight},"
            + " #{inspectionExpiry}, #{insuranceExpiry}, #{deptId}, #{createdBy}, #{updatedBy})")
    int insert(PumpRow row);

    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_UPDATE)
    @Update("UPDATE pump SET plate_no = #{p.plateNo}, owner_type = #{p.ownerType},"
            + " supplier_name = #{p.supplierName}, rent_cost = #{p.rentCost}, odometer = #{p.odometer},"
            + " chassis_height = #{p.chassisHeight}, inspection_expiry = #{p.inspectionExpiry},"
            + " insurance_expiry = #{p.insuranceExpiry}, updated_at = now(), updated_by = #{p.updatedBy},"
            + " version = version + 1 WHERE id = #{p.id} AND version = #{p.version}")
    int update(@Param("p") PumpRow row);

    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_STATUS)
    @Update("UPDATE pump SET admin_status = #{to}, updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE id = #{id} AND admin_status = #{from}")
    int updateAdminStatus(@Param("id") UUID id, @Param("from") String from, @Param("to") String to,
                          @Param("actor") UUID actor);

    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_STATUS)
    @Insert("INSERT INTO pump_status_log (id, pump_id, from_status, to_status, event_type, reason,"
            + " ref_type, ref_id, changed_by) VALUES (#{id}, #{pumpId}, #{fromStatus}, #{toStatus},"
            + " #{eventType}, #{reason}, #{refType}, #{refId}, #{changedBy})")
    int insertStatusLog(PumpStatusLogRow row);

    /** 狀態流水表無 pump 別名，可見性由服務層先校驗泵車本身（權限範圍到泵車為止）。 */
    @NoDataScope("狀態流水跟隨泵車可見性，PumpRepository 已先校驗泵車")
    @Select("SELECT * FROM pump_status_log WHERE pump_id = #{pumpId} ORDER BY changed_at DESC LIMIT 50")
    List<PumpStatusLogRow> statusLog(@Param("pumpId") UUID pumpId);

    /** 同一台泵車是否還有其它未結維修工單（避免一單完工就把車解鎖）。 */
    @NoDataScope("維修工單歸屬校驗由服務層用泵車可見性保證")
    @Select("SELECT count(*) FROM maintenance_order WHERE pump_id = #{pumpId} AND status = 'OPEN'"
            + " AND id <> #{excludeId}")
    int countOtherOpenMaintenance(@Param("pumpId") UUID pumpId, @Param("excludeId") UUID excludeId);

    @NoDataScope("型号为全局字典数据，随 pump:read 一起返回")
    @Select("SELECT * FROM pump_model WHERE is_active = true ORDER BY boom_length")
    List<PumpModelRow> listModels();

    @NoDataScope("型号主数据，服务层已受 pump:read 保护")
    @Select("SELECT * FROM pump_model WHERE id = #{id} AND is_active = true")
    PumpModelRow modelById(@Param("id") UUID id);

    /** 当日可用台数（缺口计算 §3.12）：未停用且该香港日内无占用。 */
    @NoDataScope("缺口聚合口径，alert:read 固定 ALL")
    @Select("SELECT count(*) FROM pump p WHERE p.admin_status = 'ACTIVE'"
            + " AND (#{modelId}::uuid IS NULL OR p.model_id = #{modelId})"
            + " AND NOT EXISTS (SELECT 1 FROM resource_booking b WHERE b.resource_type = 'PUMP'"
            + "   AND b.resource_id = p.id AND b.status <> 'RELEASED'"
            + "   AND b.occupied && CAST(#{day} AS tstzrange))")
    int countAvailableOnDay(@Param("day") String dayRange, @Param("modelId") UUID modelId);

    /** 泵車日历：该泵車在区间内的占用与来源。 */
    @DataScope(resource = Resource.PUMP, perm = PermCode.PUMP_READ, alias = "p")
    @Select("SELECT b.id, b.occupied::text AS occupied, b.source_type AS source_type,"
            + " b.status AS status, o.order_no AS order_no, o.status AS order_status, m.mo_no AS mo_no"
            + " FROM resource_booking b JOIN pump p ON p.id = b.resource_id"
            + " LEFT JOIN assignment a ON a.pump_booking_id = b.id"
            + " LEFT JOIN rental_order o ON o.id = a.order_id"
            + " LEFT JOIN maintenance_order m ON m.id = b.source_id AND b.source_type = 'MAINTENANCE'"
            + " WHERE b.resource_type = 'PUMP' AND b.resource_id = #{pumpId}"
            + " AND b.occupied && CAST(#{range} AS tstzrange) ORDER BY lower(b.occupied)")
    List<Map<String, Object>> calendar(@Param("pumpId") UUID pumpId, @Param("range") String range);

    @DataScope(resource = Resource.MAINTENANCE_ORDER, perm = PermCode.PUMP_MAINTENANCE)
    @Insert("INSERT INTO maintenance_order (id, mo_no, pump_id, type, fault_desc, planned_start, planned_end,"
            + " actual_start, status, vendor, cost, dept_id, created_by, updated_by)"
            + " VALUES (#{id}, #{moNo}, #{pumpId}, #{type}, #{faultDesc}, #{plannedStart}, #{plannedEnd},"
            + " #{actualStart}, #{status}, #{vendor}, #{cost}, #{deptId}, #{createdBy}, #{updatedBy})")
    int insertMaintenance(MaintenanceOrderRow row);

    @DataScope(resource = Resource.MAINTENANCE_ORDER, perm = PermCode.PUMP_MAINTENANCE)
    @Update("UPDATE maintenance_order SET status = #{m.status}, actual_start = #{m.actualStart},"
            + " actual_end = #{m.actualEnd}, cost = #{m.cost}, fault_desc = #{m.faultDesc},"
            + " updated_at = now(), updated_by = #{m.updatedBy}, version = version + 1"
            + " WHERE id = #{m.id} AND version = #{m.version}")
    int updateMaintenance(@Param("m") MaintenanceOrderRow row);

    @DataScope(resource = Resource.MAINTENANCE_ORDER, perm = PermCode.PUMP_MAINTENANCE)
    @Select("SELECT * FROM maintenance_order WHERE id = #{id}")
    MaintenanceOrderRow maintenanceById(@Param("id") UUID id);

    @DataScope(resource = Resource.MAINTENANCE_ORDER, perm = PermCode.PUMP_MAINTENANCE, alias = "m")
    @Select("<script>SELECT * FROM maintenance_order m WHERE 1 = 1"
            + "<if test=\"pumpId != null\"> AND m.pump_id = #{pumpId}</if>"
            + "<if test=\"status != null and status != ''\"> AND m.status = #{status}</if>"
            + " ORDER BY m.created_at DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<MaintenanceOrderRow> searchMaintenance(@Param("pumpId") UUID pumpId, @Param("status") String status,
                                                @Param("limit") int limit, @Param("offset") int offset);
}
