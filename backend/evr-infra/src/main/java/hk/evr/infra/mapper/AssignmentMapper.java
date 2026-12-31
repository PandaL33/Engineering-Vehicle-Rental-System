package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.AssignmentHoseWorkerRow;
import hk.evr.infra.db.entity.AssignmentRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.UUID;

/** 派工（T09/T10/T11 的载体，§3.5）。 */
@Mapper
@DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
public interface AssignmentMapper {

    String ASSIGN_VIEW = "SELECT a.*, o.order_no AS order_no, p.pump_no AS pump_no,"
            + " op.name AS operator_name, r.window_start_at AS work_start_at, r.window_end_at AS work_end_at"
            + " FROM assignment a JOIN rental_order o ON o.id = a.order_id"
            + " JOIN order_requirement r ON r.id = a.requirement_id"
            + " JOIN pump p ON p.id = a.pump_id JOIN operator op ON op.id = a.operator_id ";

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ, alias = "a")
    @Select(ASSIGN_VIEW + "WHERE a.id = #{id}")
    AssignmentRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select(ASSIGN_VIEW + "WHERE a.id = #{id}")
    AssignmentRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ, alias = "a")
    @Select(ASSIGN_VIEW + "WHERE a.order_id = #{orderId} ORDER BY a.work_date, a.seq_no")
    List<AssignmentRow> byOrder(@Param("orderId") UUID orderId);

    /** 内部系统读取：部门会签/订单详情用，可见性由调用方按订单先行校验。 */
    @NoDataScope("部門會簽與訂單詳情需跨部門讀取派工，可見性由訂單先行校驗")
    @Select(ASSIGN_VIEW + "WHERE a.order_id = #{orderId} ORDER BY a.work_date, a.seq_no")
    List<AssignmentRow> systemByOrder(@Param("orderId") UUID orderId);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ, alias = "a")
    @Select(ASSIGN_VIEW + "WHERE a.requirement_id = #{requirementId} ORDER BY a.seq_no")
    List<AssignmentRow> byRequirement(@Param("requirementId") UUID requirementId);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    @Select("SELECT count(*) FROM assignment WHERE requirement_id = #{requirementId}"
            + " AND status NOT IN ('CANCELLED', 'RELEASED')")
    int countActiveByRequirement(@Param("requirementId") UUID requirementId);

    /** 实质变更计数之和（AC-25：重提必须有变更）。 */
    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    @Select("SELECT COALESCE(sum(revision), 0) FROM assignment WHERE order_id = #{orderId}"
            + " AND status NOT IN ('CANCELLED', 'RELEASED')")
    int revisionSum(@Param("orderId") UUID orderId);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    @Select("SELECT COALESCE(max(seq_no), 0) FROM assignment WHERE requirement_id = #{requirementId}"
            + " AND pump_id = #{pumpId}")
    int maxSeq(@Param("requirementId") UUID requirementId, @Param("pumpId") UUID pumpId);

    /** 需求行级排号锁：消除 max(seq_no)+1 的并发撞唯一键。 */
    @NoDataScope("pg_advisory_xact_lock 只取事务锁，不返回业务数据")
    @Select("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(#{requirementId}::text, 7))) t")
    Integer lockRequirementSeq(@Param("requirementId") UUID requirementId);

    @Insert("INSERT INTO assignment (id, order_id, requirement_id, operator_id, pump_id, pump_booking_id,"
            + " operator_booking_id, buffer_before_min, buffer_after_min, work_date, status, override_flags,"
            + " override_reason, assigned_by, dept_id, owner_dept_id, seq_no, is_relay, revision,"
            + " created_by, updated_by)"
            + " VALUES (#{id}, #{orderId}, #{requirementId}, #{operatorId}, #{pumpId}, #{pumpBookingId},"
            + " #{operatorBookingId}, #{bufferBeforeMin}, #{bufferAfterMin}, #{workDate}, #{status},"
            + " CAST(#{overrideFlags} AS jsonb), #{overrideReason}, #{assignedBy}, #{deptId}, #{ownerDeptId},"
            + " #{seqNo}, #{isRelay}, #{revision}, #{createdBy}, #{updatedBy})")
    int insert(AssignmentRow row);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_ASSIGN, alias = "a")
    @Update("UPDATE assignment a SET operator_id = #{r.operatorId}, pump_id = #{r.pumpId},"
            + " pump_booking_id = #{r.pumpBookingId}, operator_booking_id = #{r.operatorBookingId},"
            + " buffer_before_min = #{r.bufferBeforeMin}, buffer_after_min = #{r.bufferAfterMin},"
            + " work_date = #{r.workDate}, status = #{r.status},"
            + " override_flags = CAST(#{r.overrideFlags} AS jsonb),"
            + " override_reason = #{r.overrideReason}, revision = a.revision + 1,"
            + " updated_at = now(), updated_by = #{r.updatedBy},"
            + " version = a.version + 1 WHERE a.id = #{r.id} AND a.version = #{r.version}")
    int update(@Param("r") AssignmentRow row);

    /** 狀態推進：調用方已完成可見性與狀態機校驗（派工/部門會簽/駁回共用）。 */
    @NoDataScope("派工狀態推進由服務層在完成可見性與狀態機校驗後調用")
    @Update("UPDATE assignment SET status = #{to}, updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE id = #{id} AND status = #{from}")
    int updateStatus(@Param("id") UUID id, @Param("from") String from, @Param("to") String to,
                     @Param("actor") UUID actor);

    @NoDataScope("批量狀態推進同上，僅由服務層調用")
    @Update("<script>UPDATE assignment SET status = #{to}, updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE order_id = #{orderId} AND status IN"
            + "<foreach collection=\"fromStatuses\" item=\"s\" open=\"(\" separator=\",\" close=\")\">#{s}</foreach>"
            + "</script>")
    int updateStatusBulk(@Param("orderId") UUID orderId, @Param("fromStatuses") List<String> fromStatuses,
                         @Param("to") String to, @Param("actor") UUID actor);

    /**
     * 駁喉工实派：散喉部没有 dispatch:read（派工归属 OPS），可见性由服务层
     * 按「订单可见性 + 派工归属」显式校验后放行，SQL 层不再注入 assignment.dept_id 片段。
     */
    @NoDataScope("散喉部實派駁喉工：可見性由服務層按訂單校驗，SQL 不再按派工歸屬部門過濾")
    @Insert("INSERT INTO assignment_hose_worker (id, assignment_id, worker_operator_id, work_hours,"
            + " confirmed_by, confirmed_at, created_by, updated_by)"
            + " SELECT #{r.id}, a.id, #{r.workerOperatorId}, #{r.workHours}, #{r.confirmedBy},"
            + " #{r.confirmedAt}, #{r.createdBy}, #{r.updatedBy} FROM assignment a WHERE a.id = #{r.assignmentId}")
    int insertHoseWorker(@Param("r") AssignmentHoseWorkerRow row);

    @NoDataScope("同 insertHoseWorker，服務層已校驗訂單可見性")
    @Delete("DELETE FROM assignment_hose_worker h USING assignment a"
            + " WHERE h.assignment_id = a.id AND a.id = #{assignmentId}"
            + " AND h.worker_operator_id = #{operatorId}")
    int deleteHoseWorker(@Param("assignmentId") UUID assignmentId, @Param("operatorId") UUID operatorId);

    @NoDataScope("同 insertHoseWorker，服務層已校驗訂單可見性")
    @Select("SELECT h.* FROM assignment_hose_worker h JOIN assignment a ON a.id = h.assignment_id"
            + " WHERE h.assignment_id = #{assignmentId} ORDER BY h.created_at")
    List<AssignmentHoseWorkerRow> hoseWorkers(@Param("assignmentId") UUID assignmentId);

    @NoDataScope("同 insertHoseWorker，服務層已校驗訂單可見性")
    @Select("SELECT count(*) FROM assignment_hose_worker h JOIN assignment a ON a.id = h.assignment_id"
            + " WHERE h.assignment_id = #{assignmentId}")
    int countHoseWorkers(@Param("assignmentId") UUID assignmentId);

    /**
     * 駁喉工人數增減屬於 T17a 的「實質變更」之一（AC-25），必須讓派工修訂號前進，
     * 否則「加/減駁喉工後原地重提」會被判成無變更而繞過會簽。
     */
    @NoDataScope("修訂號遞增屬派工實質變更計數，服務層已校驗訂單可見性")
    @Update("UPDATE assignment SET revision = revision + 1, updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE id = #{id}")
    int bumpRevision(@Param("id") UUID id, @Param("actor") UUID actor);
}
