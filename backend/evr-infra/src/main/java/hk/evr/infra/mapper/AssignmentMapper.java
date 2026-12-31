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

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    @Select(ASSIGN_VIEW + "WHERE a.id = #{id}")
    AssignmentRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select(ASSIGN_VIEW + "WHERE a.id = #{id}")
    AssignmentRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    @Select(ASSIGN_VIEW + "WHERE a.order_id = #{orderId} ORDER BY a.work_date, a.seq_no")
    List<AssignmentRow> byOrder(@Param("orderId") UUID orderId);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    @Select(ASSIGN_VIEW + "WHERE a.requirement_id = #{requirementId} ORDER BY a.seq_no")
    List<AssignmentRow> byRequirement(@Param("requirementId") UUID requirementId);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    @Select("SELECT count(*) FROM assignment WHERE requirement_id = #{requirementId}"
            + " AND status NOT IN ('CANCELLED', 'RELEASED')")
    int countActiveByRequirement(@Param("requirementId") UUID requirementId);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    @Select("SELECT COALESCE(max(seq_no), 0) FROM assignment WHERE requirement_id = #{requirementId}"
            + " AND pump_id = #{pumpId}")
    int maxSeq(@Param("requirementId") UUID requirementId, @Param("pumpId") UUID pumpId);

    @Insert("INSERT INTO assignment (id, order_id, requirement_id, operator_id, pump_id, pump_booking_id,"
            + " operator_booking_id, buffer_before_min, buffer_after_min, work_date, status, override_flags,"
            + " override_reason, assigned_by, dept_id, owner_dept_id, seq_no, is_relay, created_by, updated_by)"
            + " VALUES (#{id}, #{orderId}, #{requirementId}, #{operatorId}, #{pumpId}, #{pumpBookingId},"
            + " #{operatorBookingId}, #{bufferBeforeMin}, #{bufferAfterMin}, #{workDate}, #{status},"
            + " CAST(#{overrideFlags} AS jsonb), #{overrideReason}, #{assignedBy}, #{deptId}, #{ownerDeptId},"
            + " #{seqNo}, #{isRelay}, #{createdBy}, #{updatedBy})")
    int insert(AssignmentRow row);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_ASSIGN)
    @Update("UPDATE assignment SET operator_id = #{a.operatorId}, pump_id = #{a.pumpId},"
            + " pump_booking_id = #{a.pumpBookingId}, operator_booking_id = #{a.operatorBookingId},"
            + " buffer_before_min = #{a.bufferBeforeMin}, buffer_after_min = #{a.bufferAfterMin},"
            + " work_date = #{a.workDate}, override_flags = CAST(#{a.overrideFlags} AS jsonb),"
            + " override_reason = #{a.overrideReason}, updated_at = now(), updated_by = #{a.updatedBy},"
            + " version = version + 1 WHERE id = #{a.id} AND version = #{a.version}")
    int update(@Param("a") AssignmentRow row);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_ASSIGN)
    @Update("UPDATE assignment SET status = #{to}, updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE id = #{id} AND status = #{from}")
    int updateStatus(@Param("id") UUID id, @Param("from") String from, @Param("to") String to,
                     @Param("actor") UUID actor);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_ASSIGN)
    @Update("<script>UPDATE assignment SET status = #{to}, updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE order_id = #{orderId} AND status IN"
            + "<foreach collection=\"fromStatuses\" item=\"s\" open=\"(\" separator=\",\" close=\")\">#{s}</foreach>"
            + "</script>")
    int updateStatusBulk(@Param("orderId") UUID orderId, @Param("fromStatuses") List<String> fromStatuses,
                         @Param("to") String to, @Param("actor") UUID actor);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.HOSE_ASSIGN)
    @Insert("INSERT INTO assignment_hose_worker (id, assignment_id, worker_operator_id, work_hours,"
            + " confirmed_by, confirmed_at, created_by, updated_by) VALUES (#{id}, #{assignmentId},"
            + " #{workerOperatorId}, #{workHours}, #{confirmedBy}, #{confirmedAt}, #{createdBy}, #{updatedBy})")
    int insertHoseWorker(AssignmentHoseWorkerRow row);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.HOSE_ASSIGN)
    @Delete("DELETE FROM assignment_hose_worker WHERE assignment_id = #{assignmentId}"
            + " AND worker_operator_id = #{operatorId}")
    int deleteHoseWorker(@Param("assignmentId") UUID assignmentId, @Param("operatorId") UUID operatorId);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    @Select("SELECT h.*, o.name AS operator_name FROM assignment_hose_worker h"
            + " JOIN operator o ON o.id = h.worker_operator_id"
            + " WHERE h.assignment_id = #{assignmentId} ORDER BY h.created_at")
    List<AssignmentHoseWorkerRow> hoseWorkers(@Param("assignmentId") UUID assignmentId);

    @DataScope(resource = Resource.ASSIGNMENT, perm = PermCode.DISPATCH_READ)
    @Select("SELECT count(*) FROM assignment_hose_worker WHERE assignment_id = #{assignmentId}")
    int countHoseWorkers(@Param("assignmentId") UUID assignmentId);
}
