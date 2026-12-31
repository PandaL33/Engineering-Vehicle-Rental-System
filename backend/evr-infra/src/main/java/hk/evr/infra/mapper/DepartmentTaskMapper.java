package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.DepartmentTaskRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 部门任务（四部门会签，§4.5 / NC-07）。 */
@Mapper
@DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_READ)
public interface DepartmentTaskMapper {

    String TASK_VIEW = "SELECT t.*, o.order_no AS order_no FROM department_task t"
            + " JOIN rental_order o ON o.id = t.order_id ";

    /** NC-07：自然键幂等（含轮次，旧轮任务保留为 VOIDED 历史）。 */
    @Insert("INSERT INTO department_task (id, order_id, assignment_id, dept_code, task_type, status,"
            + " planned_at, payload, approval_task_id, dept_id, owner_dept_id, round_no, created_by, updated_by)"
            + " VALUES (#{id}, #{orderId}, #{assignmentId}, #{deptCode}, #{taskType}, 'PENDING',"
            + " #{plannedAt}, CAST(#{payload} AS jsonb), #{approvalTaskId}, #{deptId}, #{ownerDeptId},"
            + " #{roundNo}, #{createdBy}, #{updatedBy})"
            + " ON CONFLICT (order_id, dept_code, task_type,"
            + " COALESCE(assignment_id, '00000000-0000-0000-0000-000000000000'::uuid), round_no)"
            + " DO UPDATE SET status = 'PENDING', planned_at = EXCLUDED.planned_at,"
            + " payload = EXCLUDED.payload, approval_task_id = EXCLUDED.approval_task_id, reject_reason = NULL,"
            + " confirmed_by = NULL, confirmed_at = NULL,"
            + " updated_at = now(), version = department_task.version + 1")
    int upsert(DepartmentTaskRow row);

    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_READ, alias = "t")
    @Select(TASK_VIEW + "WHERE t.id = #{id}")
    DepartmentTaskRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select(TASK_VIEW + "WHERE t.id = #{id}")
    DepartmentTaskRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_READ, alias = "t")
    @Select("<script>" + TASK_VIEW + "WHERE 1 = 1"
            + "<if test=\"deptCode != null and deptCode != ''\"> AND t.dept_code = #{deptCode}</if>"
            + "<if test=\"status != null and status != ''\"> AND t.status = #{status}</if>"
            + "<if test=\"orderId != null\"> AND t.order_id = #{orderId}</if>"
            + "<if test=\"workDate != null\"> AND EXISTS (SELECT 1 FROM order_requirement r"
            + "   WHERE r.order_id = t.order_id AND r.work_date = #{workDate})</if>"
            + " ORDER BY t.created_at DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<DepartmentTaskRow> search(@Param("deptCode") String deptCode, @Param("status") String status,
                                   @Param("orderId") UUID orderId, @Param("workDate") LocalDate workDate,
                                   @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_READ, alias = "t")
    @Select("<script>SELECT count(*) FROM department_task t WHERE 1 = 1"
            + "<if test=\"deptCode != null and deptCode != ''\"> AND t.dept_code = #{deptCode}</if>"
            + "<if test=\"status != null and status != ''\"> AND t.status = #{status}</if>"
            + "<if test=\"orderId != null\"> AND t.order_id = #{orderId}</if>"
            + "<if test=\"workDate != null\"> AND EXISTS (SELECT 1 FROM order_requirement r"
            + "   WHERE r.order_id = t.order_id AND r.work_date = #{workDate})</if></script>")
    long count(@Param("deptCode") String deptCode, @Param("status") String status,
               @Param("orderId") UUID orderId, @Param("workDate") LocalDate workDate);

    /** 会签聚合：必须跨部门统计全部任务（评审阻断项 3）。 */
    @NoDataScope("會簽完成判定需跨部門統計全量任務，調用方已校驗本部門任務歸屬")
    @Select(TASK_VIEW + "WHERE t.order_id = #{orderId} AND t.round_no = #{roundNo}"
            + " ORDER BY t.dept_code, t.task_type")
    List<DepartmentTaskRow> byOrderRound(@Param("orderId") UUID orderId, @Param("roundNo") int roundNo);

    /**
     * 审批引擎回查执行记录（B-1）：归属与状态由 approval_task + ActionGuard 判定，
     * 此处只按订单/轮次/部门取行，避免再走部门数据范围把结果集收窄成空。
     */
    @NoDataScope("審批引擎按 order/round/dept 回查執行記錄，歸屬由 approval_task 校驗")
    @Select(TASK_VIEW + "WHERE t.order_id = #{orderId} AND t.round_no = #{roundNo}"
            + " AND t.dept_code = #{deptCode} ORDER BY t.task_type, t.created_at")
    List<DepartmentTaskRow> selectRawByOrderRoundDept(@Param("orderId") UUID orderId,
                                                      @Param("roundNo") int roundNo,
                                                      @Param("deptCode") String deptCode);

    @NoDataScope("會簽完成判定需跨部門統計")
    @Select("SELECT count(*) FROM department_task WHERE order_id = #{orderId} AND round_no = #{roundNo}"
            + " AND status = 'PENDING'")
    int countPendingAll(@Param("orderId") UUID orderId, @Param("roundNo") int roundNo);

    @NoDataScope("會簽完成判定需跨部門統計")
    @Select("SELECT count(*) FROM department_task WHERE order_id = #{orderId} AND round_no = #{roundNo}")
    int countAll(@Param("orderId") UUID orderId, @Param("roundNo") int roundNo);

    /** 訂單詳情/本部門待辦：按輪次讀取，部門成員只看得到本部門任務（TASK_READ DEPT）。 */
    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_READ, alias = "t")
    @Select(TASK_VIEW + "WHERE t.order_id = #{orderId} AND t.round_no = #{roundNo}"
            + " ORDER BY t.dept_code, t.task_type")
    List<DepartmentTaskRow> byOrderRoundScoped(@Param("orderId") UUID orderId, @Param("roundNo") int roundNo);

    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_UPDATE)
    @Update("UPDATE department_task SET planned_at = #{plannedAt}, payload = CAST(#{payload} AS jsonb),"
            + " updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = 'PENDING' AND version = #{version}")
    int updatePayload(@Param("id") UUID id, @Param("plannedAt") java.time.OffsetDateTime plannedAt,
                      @Param("payload") String payload, @Param("actor") UUID actor,
                      @Param("version") int version);

    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_APPROVE)
    @Update("UPDATE department_task SET status = 'CONFIRMED', confirmed_by = #{actor}, confirmed_at = now(),"
            + " updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = 'PENDING'")
    int confirm(@Param("id") UUID id, @Param("actor") UUID actor);

    @DataScope(resource = Resource.DEPARTMENT_TASK, perm = PermCode.TASK_APPROVE)
    @Update("UPDATE department_task SET status = 'REJECTED', reject_reason = #{reason}, confirmed_by = #{actor},"
            + " confirmed_at = now(), updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = 'PENDING'")
    int reject(@Param("id") UUID id, @Param("reason") String reason, @Param("actor") UUID actor);

    /**
     * T17：任一部门驳回后，本轮**全部**未终结任务作废（含已确认的，AC-11
     * 「其他部门确认记录作废」），跨部门，不限本部门；已驳回的那条保持 REJECTED 留证。
     */
    @NoDataScope("T17 需作廢全部部門的待辦與已確認任務，可見性由本部門任務校驗後放行")
    @Update("UPDATE department_task SET status = 'VOIDED', updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE order_id = #{orderId} AND round_no = #{roundNo}"
            + " AND status IN ('PENDING', 'CONFIRMED')")
    int voidAllByOrderRound(@Param("orderId") UUID orderId, @Param("roundNo") int roundNo,
                            @Param("actor") UUID actor);

    /** 兜底：僅作廢待辦（重提時清理可能殘留的 PENDING）。 */
    @NoDataScope("重提需清理全部部門殘留待辦，可見性由本部門任務校驗後放行")
    @Update("UPDATE department_task SET status = 'VOIDED', updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE order_id = #{orderId} AND round_no = #{roundNo}"
            + " AND status = 'PENDING'")
    int voidPendingByOrder(@Param("orderId") UUID orderId, @Param("roundNo") int roundNo,
                           @Param("actor") UUID actor);

    @NoDataScope("取消訂單需作廢全部部門任務，調用方已校驗 order:cancel")
    @Update("UPDATE department_task SET status = 'CANCELLED', updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE order_id = #{orderId} AND status IN ('PENDING', 'CONFIRMED')")
    int cancelByOrder(@Param("orderId") UUID orderId, @Param("actor") UUID actor);
}
