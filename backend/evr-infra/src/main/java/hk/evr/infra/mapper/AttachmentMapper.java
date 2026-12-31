package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.AttachmentRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.UUID;

/**
 * 附件（§3.6 移动端拍照上传）。
 *
 * <p>读取走 ATTACHMENT 资源范围（DEPT=owner_dept_id，SELF_OPERATOR=uploaded_by），
 * 写入/绑定按主键操作，可见性由服务层先校验目标单据。
 */
@Mapper
@DataScope(resource = Resource.ATTACHMENT, perm = PermCode.ATTACHMENT_READ)
public interface AttachmentMapper {

    @DataScope(resource = Resource.ATTACHMENT, perm = PermCode.ATTACHMENT_READ, alias = "a")
    @Select("SELECT a.* FROM attachment a WHERE a.id = #{id}")
    AttachmentRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("上傳/綁定流程按主鍵定位附件，所屬單據可見性由服務層校驗")
    @Select("SELECT * FROM attachment WHERE id = #{id}")
    AttachmentRow selectRawById(@Param("id") UUID id);

    @NoDataScope("上傳登記由服務層簽發 file_key 後寫入，尚無歸屬可校驗")
    @Insert("INSERT INTO attachment (id, file_key, mime, size, uploaded_by, owner_dept_id,"
            + " created_by, updated_by) VALUES (#{id}, #{fileKey}, #{mime}, #{size}, #{uploadedBy},"
            + " #{ownerDeptId}, #{createdBy}, #{updatedBy})")
    int insert(AttachmentRow row);

    /** 上传内容落盘后回写元数据（sha256/路径/去 EXIF/魔法数校验结果）。 */
    @NoDataScope("上傳內容回寫由服務層按 file_key 定位，內容不承載可瀏覽業務數據")
    @Update("UPDATE attachment SET sha256 = #{sha256}, storage_path = #{storagePath}, size = #{size},"
            + " exif_stripped = #{exifStripped}, magic_ok = #{magicOk}, updated_at = now(),"
            + " updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND storage_path IS NULL")
    int updateContent(@Param("id") UUID id, @Param("sha256") String sha256,
                      @Param("storagePath") String storagePath, @Param("size") long size,
                      @Param("exifStripped") boolean exifStripped, @Param("magicOk") boolean magicOk,
                      @Param("actor") UUID actor);

    /** 一次性绑定：owner_type 为空才可绑；已绑定同一目标由服务层幂等短路。 */
    @NoDataScope("綁定目標單據可見性與上傳人身份由服務層校驗")
    @Update("UPDATE attachment SET owner_type = #{ownerType}, owner_id = #{ownerId},"
            + " owner_dept_id = #{ownerDeptId}, bound_at = now(), updated_at = now(),"
            + " updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND owner_type IS NULL")
    int bind(@Param("id") UUID id, @Param("ownerType") String ownerType, @Param("ownerId") UUID ownerId,
             @Param("ownerDeptId") UUID ownerDeptId, @Param("actor") UUID actor);

    @NoDataScope("按已校驗的單據主鍵列出附件")
    @Select("SELECT * FROM attachment WHERE owner_type = #{ownerType} AND owner_id = #{ownerId}"
            + " ORDER BY created_at")
    List<AttachmentRow> byOwner(@Param("ownerType") String ownerType, @Param("ownerId") UUID ownerId);

    @NoDataScope("按已校驗的單據主鍵統計附件數")
    @Select("SELECT count(*) FROM attachment WHERE owner_type = #{ownerType} AND owner_id = #{ownerId}")
    int countByOwner(@Param("ownerType") String ownerType, @Param("ownerId") UUID ownerId);
}
