package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.SiteBlacklistRow;
import hk.evr.infra.db.entity.SiteRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.UUID;

/** 地盤档案与機手黑名单（F-801/F-802/F-803）。 */
@Mapper
@DataScope(resource = Resource.SITE, perm = PermCode.SITE_READ)
public interface SiteMapper {

    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_READ)
    @Select("SELECT * FROM site WHERE id = #{id} AND deleted_at IS NULL")
    SiteRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select("SELECT * FROM site WHERE id = #{id}")
    SiteRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_READ, alias = "s")
    @Select("<script>SELECT * FROM site s WHERE s.deleted_at IS NULL"
            + "<if test=\"customerId != null\"> AND s.customer_id = #{customerId}</if>"
            + "<if test=\"q != null and q != ''\"> AND (s.name ILIKE '%' || #{q} || '%'"
            + " OR s.site_no ILIKE '%' || #{q} || '%')</if>"
            + " ORDER BY s.site_no LIMIT #{limit} OFFSET #{offset}</script>")
    List<SiteRow> search(@Param("customerId") UUID customerId, @Param("q") String q,
                         @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_READ, alias = "s")
    @Select("<script>SELECT count(*) FROM site s WHERE s.deleted_at IS NULL"
            + "<if test=\"customerId != null\"> AND s.customer_id = #{customerId}</if>"
            + "<if test=\"q != null and q != ''\"> AND (s.name ILIKE '%' || #{q} || '%'"
            + " OR s.site_no ILIKE '%' || #{q} || '%')</if></script>")
    long count(@Param("customerId") UUID customerId, @Param("q") String q);

    @Insert("INSERT INTO site (id, site_no, name, customer_id, address, geo_lat, geo_lng, supervisor_name,"
            + " supervisor_phone, access_from, access_to, requires_inspection, specified_pump_model_id,"
            + " max_footprint_l, max_footprint_w, max_chassis_height, default_hose_workers, zone, dept_id,"
            + " created_by, updated_by) VALUES (#{id}, #{siteNo}, #{name}, #{customerId}, #{address},"
            + " #{geoLat}, #{geoLng}, #{supervisorName}, #{supervisorPhone}, #{accessFrom}, #{accessTo},"
            + " #{requiresInspection}, #{specifiedPumpModelId}, #{maxFootprintL}, #{maxFootprintW},"
            + " #{maxChassisHeight}, #{defaultHoseWorkers}, #{zone}, #{deptId}, #{createdBy}, #{updatedBy})")
    int insert(SiteRow row);

    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_UPDATE)
    @Update("UPDATE site SET name = #{s.name}, address = #{s.address}, supervisor_name = #{s.supervisorName},"
            + " supervisor_phone = #{s.supervisorPhone}, access_from = #{s.accessFrom}, access_to = #{s.accessTo},"
            + " requires_inspection = #{s.requiresInspection}, specified_pump_model_id = #{s.specifiedPumpModelId},"
            + " max_footprint_l = #{s.maxFootprintL}, max_footprint_w = #{s.maxFootprintW},"
            + " max_chassis_height = #{s.maxChassisHeight}, default_hose_workers = #{s.defaultHoseWorkers},"
            + " zone = #{s.zone}, updated_at = now(), updated_by = #{s.updatedBy}, version = version + 1"
            + " WHERE id = #{s.id} AND version = #{s.version}")
    int update(@Param("s") SiteRow row);

    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_READ, alias = "s")
    @Select("SELECT b.* FROM site_operator_blacklist b JOIN site s ON s.id = b.site_id"
            + " WHERE b.site_id = #{siteId} AND b.released_at IS NULL ORDER BY b.added_at DESC")
    List<SiteBlacklistRow> activeBlacklist(@Param("siteId") UUID siteId);

    /** 候选过滤用：某機手是否在该地盤生效黑名单内。 */
    @NoDataScope("候选硬约束内部判定，结果不回传原始行")
    @Select("SELECT count(*) FROM site_operator_blacklist WHERE site_id = #{siteId}"
            + " AND operator_id = #{operatorId} AND released_at IS NULL")
    int countActiveBlacklist(@Param("siteId") UUID siteId, @Param("operatorId") UUID operatorId);

    @DataScope(resource = Resource.SITE, perm = PermCode.SITE_BLACKLIST)
    @Insert("INSERT INTO site_operator_blacklist (id, site_id, operator_id, reason, added_by, created_by,"
            + " updated_by) VALUES (#{id}, #{siteId}, #{operatorId}, #{reason}, #{addedBy}, #{addedBy}, #{addedBy})")
    int insertBlacklist(SiteBlacklistRow row);

    /**
     * 解除黑名單：可見性由服務層先 {@code siteRepository.get(siteId)} 校驗（地盤 scoped 讀），
     * 這裡再以 {@code site_id} 綁定，杜絕拿本部門地盤權限改他人地盤的黑名單行。
     * 不能沿用 {@code @DataScope(SITE)}：注入片段會指向 site 表，而本語句更新的是黑名單表（42703）。
     */
    @NoDataScope("地盤可見性由服務層 scoped 讀校驗，並以 site_id 綁定黑名單行歸屬")
    @Update("UPDATE site_operator_blacklist SET released_at = now(), release_approved_by = #{actor},"
            + " updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND site_id = #{siteId} AND released_at IS NULL")
    int releaseBlacklist(@Param("id") UUID id, @Param("siteId") UUID siteId, @Param("actor") UUID actor);

    /** 地盤转场耗时（M-04）：未配置返回 null，由默认缓冲兜底。 */
    @NoDataScope("轉場矩陣為全局主數據，單條時長不承載業務明細")
    @Select("SELECT minutes FROM site_transfer_matrix WHERE from_site_id = #{from} AND to_site_id = #{to}")
    Integer transferMinutes(@Param("from") UUID fromSiteId, @Param("to") UUID toSiteId);
}
