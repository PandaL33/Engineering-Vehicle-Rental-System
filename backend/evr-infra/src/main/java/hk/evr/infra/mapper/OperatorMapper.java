package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.OperatorCandidateRow;
import hk.evr.infra.db.entity.OperatorLicenseRow;
import hk.evr.infra.db.entity.OperatorRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 機手档案、证件与候选（F-701/F-702，§3.11 H 系列）。 */
@Mapper
@DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_READ)
public interface OperatorMapper {

    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_READ)
    @Select("SELECT * FROM operator WHERE id = #{id}")
    OperatorRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select("SELECT * FROM operator WHERE id = #{id}")
    OperatorRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_READ, alias = "o")
    @Select("<script>SELECT * FROM operator o WHERE 1 = 1"
            + "<if test=\"q != null and q != ''\"> AND (o.name ILIKE '%' || #{q} || '%'"
            + " OR o.operator_no ILIKE '%' || #{q} || '%' OR o.phone LIKE '%' || #{q} || '%')</if>"
            + "<if test=\"level != null and level != ''\"> AND o.level = #{level}</if>"
            + "<if test=\"status != null and status != ''\"> AND o.status = #{status}</if>"
            + " ORDER BY o.operator_no LIMIT #{limit} OFFSET #{offset}</script>")
    List<OperatorRow> search(@Param("q") String q, @Param("level") String level, @Param("status") String status,
                             @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_READ, alias = "o")
    @Select("<script>SELECT count(*) FROM operator o WHERE 1 = 1"
            + "<if test=\"q != null and q != ''\"> AND (o.name ILIKE '%' || #{q} || '%'"
            + " OR o.operator_no ILIKE '%' || #{q} || '%' OR o.phone LIKE '%' || #{q} || '%')</if>"
            + "<if test=\"level != null and level != ''\"> AND o.level = #{level}</if>"
            + "<if test=\"status != null and status != ''\"> AND o.status = #{status}</if></script>")
    long count(@Param("q") String q, @Param("level") String level, @Param("status") String status);

    /** §3.11：一次查询给出全部機手与 H-01～H-05 逐项结果 + 熟练度/距离输入。 */
    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_READ, alias = "o")
    @Select("SELECT o.id, o.operator_no, o.name, o.level, o.phone, o.employment, o.status,"
            + " o.home_geo_lat, o.home_geo_lng, COALESCE(sk.score, 0) AS skill_score,"
            + " (SELECT max(l.valid_to) FROM operator_license l WHERE l.operator_id = o.id) AS latest_license_expiry,"
            + " (SELECT count(*) FROM operator_license l WHERE l.operator_id = o.id) AS license_count,"
            + " (o.level = 'BIG' OR (SELECT pm.size_class FROM pump_model pm WHERE pm.id = #{modelId}) = 'SMALL') AS ok_h01_level,"
            + " NOT EXISTS (SELECT 1 FROM site_operator_blacklist b WHERE b.site_id = #{siteId}"
            + "   AND b.operator_id = o.id AND b.released_at IS NULL) AS ok_h02_blacklist,"
            + " (NOT s.requires_inspection OR (EXISTS (SELECT 1 FROM operator_license l"
            + "     WHERE l.operator_id = o.id)"
            + "   AND NOT EXISTS (SELECT 1 FROM operator_license l WHERE l.operator_id = o.id"
            + "     AND (l.valid_to IS NULL OR l.valid_to < #{workDate})))) AS ok_h03_license,"
            + " NOT EXISTS (SELECT 1 FROM resource_booking b WHERE b.resource_type = 'OPERATOR'"
            + "   AND b.resource_id = o.id AND b.status <> 'RELEASED'"
            + "   AND b.occupied && CAST(#{window} AS tstzrange)) AS ok_h04_time,"
            + " (o.status = 'AVAILABLE') AS ok_h05_status,"
            // M2 遗留：H-04 同样区分实重叠与间隔不足，并给出所需/实际间隔
            + " (SELECT CASE WHEN b5.occupied && CAST(#{rawWindow} AS tstzrange) THEN 'OVERLAP' ELSE 'GAP' END"
            + "   FROM resource_booking b5 WHERE b5.resource_type = 'OPERATOR' AND b5.resource_id = o.id"
            + "   AND b5.status <> 'RELEASED' AND b5.occupied && CAST(#{window} AS tstzrange)"
            + "   ORDER BY lower(b5.occupied) LIMIT 1) AS conflict_type,"
            + " #{bufferMin} AS required_gap_min,"
            + " (SELECT min(GREATEST("
            + "     EXTRACT(EPOCH FROM (lower(b6.occupied) - upper(CAST(#{rawWindow} AS tstzrange)))) / 60,"
            + "     EXTRACT(EPOCH FROM (lower(CAST(#{rawWindow} AS tstzrange)) - upper(b6.occupied))) / 60))"
            + "   FROM resource_booking b6 WHERE b6.resource_type = 'OPERATOR' AND b6.resource_id = o.id"
            + "   AND b6.status <> 'RELEASED' AND b6.occupied && CAST(#{window} AS tstzrange)"
            + "   AND NOT (b6.occupied && CAST(#{rawWindow} AS tstzrange))) AS actual_gap_min"
            + " FROM operator o CROSS JOIN site s"
            + " LEFT JOIN operator_skill sk ON sk.operator_id = o.id AND sk.pump_model_id = #{modelId}"
            + " WHERE s.id = #{siteId} ORDER BY o.operator_no")
    List<OperatorCandidateRow> candidates(@Param("siteId") UUID siteId, @Param("modelId") UUID modelId,
                                          @Param("workDate") LocalDate workDate,
                                          @Param("window") String window, @Param("rawWindow") String rawWindow,
                                          @Param("bufferMin") int bufferMin);

    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_UPDATE)
    @Insert("INSERT INTO operator (id, operator_no, name, level, phone, home_address, home_geo_lat,"
            + " home_geo_lng, employment, vendor_name, status, dept_id, created_by, updated_by)"
            + " VALUES (#{id}, #{operatorNo}, #{name}, #{level}, #{phone}, #{homeAddress}, #{homeGeoLat},"
            + " #{homeGeoLng}, #{employment}, #{vendorName}, #{status}, #{deptId}, #{createdBy}, #{updatedBy})")
    int insert(OperatorRow row);

    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_UPDATE)
    @Update("UPDATE operator SET name = #{o.name}, level = #{o.level}, phone = #{o.phone},"
            + " home_address = #{o.homeAddress}, home_geo_lat = #{o.homeGeoLat}, home_geo_lng = #{o.homeGeoLng},"
            + " employment = #{o.employment}, vendor_name = #{o.vendorName}, status = #{o.status},"
            + " updated_at = now(), updated_by = #{o.updatedBy}, version = version + 1"
            + " WHERE id = #{o.id} AND version = #{o.version}")
    int update(@Param("o") OperatorRow row);

    /** 證件明細表無 operator 別名，可見性由服務層先校驗機手本身（權限範圍到機手為止）。 */
    @NoDataScope("證件明細跟隨機手可見性，OperatorRepository 已先校驗機手")
    @Select("SELECT * FROM operator_license WHERE operator_id = #{operatorId} ORDER BY valid_to DESC")
    List<OperatorLicenseRow> licenses(@Param("operatorId") UUID operatorId);

    @DataScope(resource = Resource.OPERATOR, perm = PermCode.OPERATOR_UPDATE)
    @Insert("INSERT INTO operator_license (id, operator_id, license_type, license_no, valid_from, valid_to,"
            + " file_id, verified, created_by, updated_by) VALUES (#{id}, #{operatorId}, #{licenseType},"
            + " #{licenseNo}, #{validFrom}, #{validTo}, #{fileId}, #{verified}, #{createdBy}, #{updatedBy})")
    int insertLicense(OperatorLicenseRow row);
}
