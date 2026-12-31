package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.MobileTaskRow;
import hk.evr.infra.db.entity.WorksheetCopyRow;
import hk.evr.infra.db.entity.WorksheetMaterialRow;
import hk.evr.infra.db.entity.WorksheetRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 施工單聚合（§3.6 / AC-20）：主表 + 材料行 + 一式三份联次。
 *
 * <p>读取按 WORKSHEET 资源范围（DEPT=owner_dept_id，移动端轻账号=所属派工的機手）；
 * 状态推进一律 CAS（version + 期望状态），保证并发提交/审核只有一次成功。
 */
@Mapper
@DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_READ)
public interface WorksheetMapper {

    String VIEW = "SELECT w.*, o.order_no AS order_no, c.name AS customer_name, s.name AS site_name,"
            + " p.pump_no AS pump_no, op.name AS operator_name, r.work_date AS work_date"
            + " FROM worksheet w"
            + " JOIN rental_order o ON o.id = w.order_id"
            + " JOIN customer c ON c.id = o.customer_id"
            + " JOIN site s ON s.id = o.site_id"
            + " JOIN assignment a ON a.id = w.assignment_id"
            + " JOIN pump p ON p.id = a.pump_id"
            + " JOIN operator op ON op.id = a.operator_id"
            + " JOIN order_requirement r ON r.id = a.requirement_id ";

    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_READ, alias = "w")
    @Select(VIEW + "WHERE w.id = #{id}")
    WorksheetRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select(VIEW + "WHERE w.id = #{id}")
    WorksheetRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_READ, alias = "w")
    @Select("<script>" + VIEW + "WHERE 1 = 1"
            + "<if test=\"status != null and status != ''\"> AND w.review_status = #{status}</if>"
            + "<if test=\"orderId != null\"> AND w.order_id = #{orderId}</if>"
            + " ORDER BY w.created_at DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<WorksheetRow> search(@Param("status") String status, @Param("orderId") UUID orderId,
                              @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.WORKSHEET, perm = PermCode.WORKSHEET_READ, alias = "w")
    @Select("<script>SELECT count(*) FROM worksheet w WHERE 1 = 1"
            + "<if test=\"status != null and status != ''\"> AND w.review_status = #{status}</if>"
            + "<if test=\"orderId != null\"> AND w.order_id = #{orderId}</if></script>")
    long count(@Param("status") String status, @Param("orderId") UUID orderId);

    /** 幂等建单：client_request_id 唯一（命中由服务层回查返回既有单据）。 */
    @NoDataScope("施工單錄入由服務層校驗派工歸屬後寫入")
    @Insert("INSERT INTO worksheet (id, sheet_no, order_id, assignment_id, pump_model_actual, check_in_at,"
            + " check_out_at, work_hours, overtime_hours, is_adjusted, adjust_reason, source, review_status,"
            + " dept_id, owner_dept_id, client_request_id, created_by, updated_by)"
            + " VALUES (#{id}, #{sheetNo}, #{orderId}, #{assignmentId}, #{pumpModelActual}, #{checkInAt},"
            + " #{checkOutAt}, #{workHours}, #{overtimeHours}, #{isAdjusted}, #{adjustReason}, #{source},"
            + " #{reviewStatus}, #{deptId}, #{ownerDeptId}, #{clientRequestId,jdbcType=OTHER}, #{createdBy}, #{updatedBy})")
    int insert(WorksheetRow row);

    /** 编辑草稿/驳回补录；审核锁定后 0 行（服务层翻译成 409）。 */
    @NoDataScope("草稿編輯由服務層校驗可見性、歸屬與可編輯狀態後調用")
    @Update("UPDATE worksheet SET pump_model_actual = #{pumpModelActual}, check_in_at = #{checkInAt},"
            + " check_out_at = #{checkOutAt}, work_hours = #{workHours}, overtime_hours = #{overtimeHours},"
            + " is_adjusted = #{isAdjusted}, adjust_reason = #{adjustReason}, updated_at = now(),"
            + " updated_by = #{updatedBy}, version = version + 1"
            + " WHERE id = #{id} AND version = #{version} AND review_status IN ('DRAFT', 'REJECTED')")
    int updateDraft(WorksheetRow row);

    /** 提交审核：DRAFT/REJECTED → PENDING，同时落幂等键与提交人。 */
    @NoDataScope("提交由服務層校驗歸屬、照片與工時後調用")
    @Update("UPDATE worksheet SET review_status = 'PENDING', submitted_by = #{actor}, submitted_at = now(),"
            + " client_request_id = COALESCE(client_request_id, #{clientRequestId,jdbcType=OTHER}), updated_at = now(),"
            + " updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND version = #{version} AND review_status IN ('DRAFT', 'REJECTED')")
    int submit(@Param("id") UUID id, @Param("actor") UUID actor, @Param("clientRequestId") UUID clientRequestId,
               @Param("version") int version);

    @NoDataScope("AP-7 通過由審批處理器按對象主鍵推進，歸屬已由 ActionGuard 校驗")
    @Update("UPDATE worksheet SET review_status = 'APPROVED', review_by = #{actor}, review_at = now(),"
            + " reject_reason = NULL, updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND review_status = 'PENDING'")
    int markApproved(@Param("id") UUID id, @Param("actor") UUID actor);

    @NoDataScope("AP-7 駁回由審批處理器按對象主鍵推進，歸屬已由 ActionGuard 校驗")
    @Update("UPDATE worksheet SET review_status = 'REJECTED', review_by = #{actor}, review_at = now(),"
            + " reject_reason = #{reason}, updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND review_status = 'PENDING'")
    int markRejected(@Param("id") UUID id, @Param("actor") UUID actor, @Param("reason") String reason);

    /** 管理者重开：APPROVED → DRAFT，version+1（旧审批实例保留供审计）。 */
    @NoDataScope("重開僅管理者可執行，服務層已校驗 level=ADMIN 且狀態為 APPROVED")
    @Update("UPDATE worksheet SET review_status = 'DRAFT', review_by = NULL, review_at = NULL,"
            + " reject_reason = #{reason}, updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND review_status = 'APPROVED'")
    int reopen(@Param("id") UUID id, @Param("reason") String reason, @Param("actor") UUID actor);

    @NoDataScope("建立草稿時同步寫入一式三份聯次，歸屬由服務層校驗")
    @Insert("INSERT INTO worksheet_copy (id, worksheet_id, copy_color, created_by, updated_by)"
            + " VALUES (#{id}, #{worksheetId}, #{copyColor}, #{actor}, #{actor})")
    int insertCopy(@Param("id") UUID id, @Param("worksheetId") UUID worksheetId,
                   @Param("copyColor") String copyColor, @Param("actor") UUID actor);

    @NoDataScope("綁定照片由服務層校驗照片歸屬後按單據主鍵寫入")
    @Insert("INSERT INTO worksheet_copy (id, worksheet_id, copy_color, file_id, handed_at, created_by, updated_by)"
            + " VALUES (#{id}, #{worksheetId}, #{copyColor}, #{fileId}, now(), #{actor}, #{actor})"
            + " ON CONFLICT (worksheet_id, copy_color) DO UPDATE SET file_id = EXCLUDED.file_id,"
            + " handed_at = now(), updated_at = now(), updated_by = EXCLUDED.updated_by,"
            + " version = worksheet_copy.version + 1")
    int upsertCopyFile(@Param("id") UUID id, @Param("worksheetId") UUID worksheetId,
                       @Param("copyColor") String copyColor, @Param("fileId") UUID fileId,
                       @Param("actor") UUID actor);

    @NoDataScope("按已校驗的施工單主鍵讀取聯次")
    @Select("SELECT * FROM worksheet_copy WHERE worksheet_id = #{worksheetId} ORDER BY copy_color")
    List<WorksheetCopyRow> copies(@Param("worksheetId") UUID worksheetId);

    @NoDataScope("材料行由服務層在施工單可見性校驗後讀寫")
    @Insert("INSERT INTO worksheet_material (id, worksheet_id, material_id, qty, unit,"
            + " unit_price_snapshot, amount, created_by, updated_by)"
            + " VALUES (#{id}, #{worksheetId}, #{materialId}, #{qty}, #{unit},"
            + " #{unitPriceSnapshot}, #{amount}, #{createdBy}, #{updatedBy})")
    int insertMaterial(WorksheetMaterialRow row);

    @NoDataScope("替換材料行前先清空舊行，施工單歸屬由服務層校驗")
    @org.apache.ibatis.annotations.Delete("DELETE FROM worksheet_material WHERE worksheet_id = #{worksheetId}")
    int deleteMaterials(@Param("worksheetId") UUID worksheetId);

    @NoDataScope("按已校驗的施工單主鍵讀取材料行")
    @Select("SELECT wm.*, m.name AS material_name, m.code AS material_code FROM worksheet_material wm"
            + " JOIN material m ON m.id = wm.material_id WHERE wm.worksheet_id = #{worksheetId}"
            + " ORDER BY m.code")
    List<WorksheetMaterialRow> materials(@Param("worksheetId") UUID worksheetId);

    @NoDataScope("訂單進度校驗前服務層已校驗訂單可見性")
    @Select("SELECT count(*) FROM worksheet WHERE order_id = #{orderId}")
    int countByOrder(@Param("orderId") UUID orderId);

    @NoDataScope("訂單進度校驗前服務層已校驗訂單可見性")
    @Select("SELECT count(*) FROM worksheet WHERE order_id = #{orderId}"
            + " AND review_status IN ('PENDING', 'APPROVED')")
    int countSubmittedByOrder(@Param("orderId") UUID orderId);

    @NoDataScope("訂單進度校驗前服務層已校驗訂單可見性")
    @Select("SELECT count(*) FROM worksheet WHERE order_id = #{orderId} AND review_status = 'APPROVED'")
    int countApprovedByOrder(@Param("orderId") UUID orderId);

    @NoDataScope("報價生成需取全單已審施工單，服務層已校驗訂單可見性與狀態")
    @Select("SELECT * FROM worksheet WHERE order_id = #{orderId} AND review_status = 'APPROVED'"
            + " ORDER BY created_at")
    List<WorksheetRow> approvedByOrder(@Param("orderId") UUID orderId);

    @NoDataScope("報價生成需取全單施工單以生成缺失清單，服務層已校驗訂單可見性")
    @Select("SELECT * FROM worksheet WHERE order_id = #{orderId} ORDER BY created_at")
    List<WorksheetRow> byOrder(@Param("orderId") UUID orderId);

    /** 移动端「我的任务」：operator 绑定优先，未绑定機手时退化为本部门派工（服务层决定参数）。 */
    @NoDataScope("移動端任務按 operator 或本部門顯式過濾，身份由登入上下文確定")
    @Select("SELECT a.id AS assignment_id, a.order_id, o.order_no, c.name AS customer_name,"
            + " s.name AS site_name, r.work_date, r.time_from, r.time_to, p.pump_no, a.status AS assignment_status,"
            + " w.id AS worksheet_id, w.sheet_no AS worksheet_no, w.review_status"
            + " FROM assignment a"
            + " JOIN rental_order o ON o.id = a.order_id"
            + " JOIN customer c ON c.id = o.customer_id"
            + " JOIN site s ON s.id = o.site_id"
            + " JOIN order_requirement r ON r.id = a.requirement_id"
            + " JOIN pump p ON p.id = a.pump_id"
            + " LEFT JOIN worksheet w ON w.assignment_id = a.id"
            + " WHERE a.status IN ('DEPT_CONFIRMED', 'ACTIVE', 'DONE')"
            + " AND ((#{operatorId,jdbcType=OTHER}::uuid IS NOT NULL"
            + "   AND a.operator_id = #{operatorId,jdbcType=OTHER}::uuid)"
            + "   OR (#{operatorId,jdbcType=OTHER}::uuid IS NULL AND a.dept_id = #{deptId,jdbcType=OTHER}::uuid))"
            + " ORDER BY r.work_date DESC, a.seq_no LIMIT 50")
    List<MobileTaskRow> myTasks(@Param("operatorId") UUID operatorId, @Param("deptId") UUID deptId);

    /** 提交时校验工时是否被人工修正（留痕用）。 */
    @NoDataScope("按已校驗的施工單主鍵讀取原始工時")
    @Select("SELECT work_hours FROM worksheet WHERE id = #{id}")
    BigDecimal rawWorkHours(@Param("id") UUID id);

    /** 最近一次提交时间（AC-20 秒级可见性断言用）。 */
    @NoDataScope("按已校驗的施工單主鍵讀取提交時間")
    @Select("SELECT submitted_at FROM worksheet WHERE id = #{id}")
    OffsetDateTime submittedAt(@Param("id") UUID id);

    /** 移动端幂等：同一 client_request_id 只建一次单。 */
    @NoDataScope("冪等回查由服務層在建立前後按冪等鍵定位，不承載可瀏覽數據")
    @Select("SELECT * FROM worksheet WHERE client_request_id = #{clientRequestId}")
    WorksheetRow byClientRequestId(@Param("clientRequestId") UUID clientRequestId);

    /** 一单一机一张：按派工回查既有施工單。 */
    @NoDataScope("一單一機一張回查由服務層在派工歸屬校驗後執行")
    @Select("SELECT * FROM worksheet WHERE assignment_id = #{assignmentId}")
    WorksheetRow byAssignment(@Param("assignmentId") UUID assignmentId);
}
