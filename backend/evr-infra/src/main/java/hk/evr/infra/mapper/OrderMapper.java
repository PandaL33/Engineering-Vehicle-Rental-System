package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.OrderRequirementRow;
import hk.evr.infra.db.entity.OrderStateTransitionRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 订单聚合根与需求行（§3.5、§4.3）。 */
@Mapper
@DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_READ)
public interface OrderMapper {

    String ORDER_VIEW = "SELECT o.*, c.name AS customer_name, s.name AS site_name"
            + " FROM rental_order o JOIN customer c ON c.id = o.customer_id"
            + " JOIN site s ON s.id = o.site_id ";

    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_READ, alias = "o")
    @Select(ORDER_VIEW + "WHERE o.id = #{id}")
    RentalOrderRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select(ORDER_VIEW + "WHERE o.id = #{id}")
    RentalOrderRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_READ, alias = "o")
    @Select("<script>" + ORDER_VIEW + "WHERE 1 = 1"
            + "<if test=\"status != null and status != ''\"> AND o.status = #{status}</if>"
            + "<if test=\"customerId != null\"> AND o.customer_id = #{customerId}</if>"
            + "<if test=\"q != null and q != ''\"> AND (o.order_no ILIKE '%' || #{q} || '%'"
            + " OR c.name ILIKE '%' || #{q} || '%' OR s.name ILIKE '%' || #{q} || '%')</if>"
            + "<if test=\"dateFrom != null\"> AND EXISTS (SELECT 1 FROM order_requirement r"
            + "   WHERE r.order_id = o.id AND r.work_date &gt;= #{dateFrom})</if>"
            + "<if test=\"dateTo != null\"> AND EXISTS (SELECT 1 FROM order_requirement r"
            + "   WHERE r.order_id = o.id AND r.work_date &lt;= #{dateTo})</if>"
            + " ORDER BY o.created_at DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<RentalOrderRow> search(@Param("status") String status, @Param("customerId") UUID customerId,
                                @Param("q") String q, @Param("dateFrom") LocalDate dateFrom,
                                @Param("dateTo") LocalDate dateTo,
                                @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_READ, alias = "o")
    @Select("<script>SELECT count(*) FROM rental_order o JOIN customer c ON c.id = o.customer_id"
            + " JOIN site s ON s.id = o.site_id WHERE 1 = 1"
            + "<if test=\"status != null and status != ''\"> AND o.status = #{status}</if>"
            + "<if test=\"customerId != null\"> AND o.customer_id = #{customerId}</if>"
            + "<if test=\"q != null and q != ''\"> AND (o.order_no ILIKE '%' || #{q} || '%'"
            + " OR c.name ILIKE '%' || #{q} || '%' OR s.name ILIKE '%' || #{q} || '%')</if>"
            + "<if test=\"dateFrom != null\"> AND EXISTS (SELECT 1 FROM order_requirement r"
            + "   WHERE r.order_id = o.id AND r.work_date &gt;= #{dateFrom})</if>"
            + "<if test=\"dateTo != null\"> AND EXISTS (SELECT 1 FROM order_requirement r"
            + "   WHERE r.order_id = o.id AND r.work_date &lt;= #{dateTo})</if></script>")
    long count(@Param("status") String status, @Param("customerId") UUID customerId, @Param("q") String q,
               @Param("dateFrom") LocalDate dateFrom, @Param("dateTo") LocalDate dateTo);

    @Insert("INSERT INTO rental_order (id, order_no, customer_id, site_id, supervisor_name, supervisor_phone,"
            + " source, status, is_urgent, remark, raw_message, dept_id, owner_dept_id, created_by, updated_by)"
            + " VALUES (#{id}, #{orderNo}, #{customerId}, #{siteId}, #{supervisorName}, #{supervisorPhone},"
            + " #{source}, #{status}, #{isUrgent}, #{remark}, #{rawMessage}, #{deptId}, #{ownerDeptId},"
            + " #{createdBy}, #{updatedBy})")
    int insert(RentalOrderRow row);

    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_UPDATE)
    @Update("UPDATE rental_order SET customer_id = #{o.customerId}, site_id = #{o.siteId},"
            + " supervisor_name = #{o.supervisorName}, supervisor_phone = #{o.supervisorPhone},"
            + " is_urgent = #{o.isUrgent}, remark = #{o.remark}, updated_at = now(),"
            + " updated_by = #{o.updatedBy}, version = version + 1"
            + " WHERE id = #{o.id} AND version = #{o.version}")
    int update(@Param("o") RentalOrderRow row);

    /** 状态 CAS：并发下只有一个请求成功（T09/T10 幂等基础）。 */
    /** 状态推进：可见性/状态机/权限由调用方先校验（§6.1），此处只做 CAS。 */
    @NoDataScope("狀態 CAS 由服務層在已校驗訂單可見性與狀態機後調用")
    @Update("UPDATE rental_order SET status = #{to}, updated_at = now(), updated_by = #{actor},"
            + " owner_dept_id = #{ownerDeptId,jdbcType=OTHER}, version = version + 1"
            + " WHERE id = #{id} AND status = #{from} AND version = #{version}")
    int updateStatus(@Param("id") UUID id, @Param("from") String from, @Param("to") String to,
                     @Param("ownerDeptId") UUID ownerDeptId, @Param("actor") UUID actor,
                     @Param("version") int version);

    @NoDataScope("取消由服務層校驗 order:cancel 可見範圍與狀態機後調用")
    @Update("UPDATE rental_order SET status = 'CANCELLED', cancel_reason = #{reason}, cancel_by = #{actorName},"
            + " cancelled_at = now(), updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = #{from} AND version = #{version}")
    int cancel(@Param("id") UUID id, @Param("from") String from, @Param("reason") String reason,
               @Param("actorName") String actorName, @Param("actor") UUID actor, @Param("version") int version);

    /** T17a：重提輪次計數（AC-25 要求 reroute_count 與 round_no 同步 +1）。 */
    @NoDataScope("重提計數由服務層在完成狀態機與可見性校驗後調用")
    @Update("UPDATE rental_order SET reroute_count = reroute_count + 1, updated_at = now(),"
            + " updated_by = #{actor}, version = version + 1 WHERE id = #{id}")
    int incrementReroute(@Param("id") UUID id, @Param("actor") UUID actor);

    /** X-06：整張訂單最早作業開始（不含已取消需求行），拖車時序校驗用。 */
    @NoDataScope("拖車時序校驗需跨需求行取整單最小窗口，服務層已校驗本部門任務歸屬")
    @Select("SELECT min(window_start_at) FROM order_requirement"
            + " WHERE order_id = #{orderId} AND status <> 'CANCELLED'")
    java.time.OffsetDateTime earliestWindowStart(@Param("orderId") UUID orderId);

    @NoDataScope("流水由服務層在已完成權限校驗後寫入（append-only）")
    @Insert("INSERT INTO order_state_transition (id, order_id, from_status, to_status, action_code, actor_id,"
            + " actor_dept, reason, payload, request_id) VALUES (#{id}, #{orderId}, #{fromStatus}, #{toStatus},"
            + " #{actionCode}, #{actorId}, #{actorDept}, #{reason}, CAST(#{payload} AS jsonb), #{requestId})")
    int insertTransition(OrderStateTransitionRow row);

    @NoDataScope("訂單可見性由服務層先行校驗，流水本身不再重複過濾")
    @Select("SELECT * FROM order_state_transition WHERE order_id = #{orderId} ORDER BY created_at")
    List<OrderStateTransitionRow> transitions(@Param("orderId") UUID orderId);

    @DataScope(resource = Resource.ORDER_REQUIREMENT, perm = PermCode.ORDER_READ, alias = "r")
    @Select("SELECT r.*, pm.name AS pump_model_name FROM order_requirement r"
            + " JOIN pump_model pm ON pm.id = r.pump_model_id"
            + " WHERE r.order_id = #{orderId} ORDER BY r.line_no")
    List<OrderRequirementRow> requirements(@Param("orderId") UUID orderId);

    @DataScope(resource = Resource.ORDER_REQUIREMENT, perm = PermCode.ORDER_READ)
    @Select("SELECT * FROM order_requirement WHERE id = #{id}")
    OrderRequirementRow requirementScopedById(@Param("id") UUID id);

    @NoDataScope("派工服务在已校验订单范围后按需求行读取")
    @Select("SELECT * FROM order_requirement WHERE id = #{id}")
    OrderRequirementRow requirementRawById(@Param("id") UUID id);

    @Insert("INSERT INTO order_requirement (id, order_id, line_no, work_date, time_from, time_to,"
            + " window_start_at, window_end_at, pump_model_id, size_class, pump_qty, hose_worker_qty,"
            + " need_inspection, status, remark, created_by, updated_by)"
            + " VALUES (#{id}, #{orderId}, #{lineNo}, #{workDate}, #{timeFrom}, #{timeTo}, #{windowStartAt},"
            + " #{windowEndAt}, #{pumpModelId}, #{sizeClass}, #{pumpQty}, #{hoseWorkerQty}, #{needInspection},"
            + " #{status}, #{remark}, #{createdBy}, #{updatedBy})")
    int insertRequirement(OrderRequirementRow row);

    @DataScope(resource = Resource.ORDER_REQUIREMENT, perm = PermCode.ORDER_UPDATE)
    @Update("UPDATE order_requirement SET work_date = #{r.workDate}, time_from = #{r.timeFrom},"
            + " time_to = #{r.timeTo}, window_start_at = #{r.windowStartAt}, window_end_at = #{r.windowEndAt},"
            + " pump_model_id = #{r.pumpModelId}, size_class = #{r.sizeClass}, pump_qty = #{r.pumpQty},"
            + " hose_worker_qty = #{r.hoseWorkerQty}, need_inspection = #{r.needInspection},"
            + " updated_at = now(), updated_by = #{r.updatedBy}, version = version + 1"
            + " WHERE id = #{r.id} AND version = #{r.version}")
    int updateRequirement(@Param("r") OrderRequirementRow row);

    @NoDataScope("需求行狀態由服務層按訂單可見性與派工結果推進")
    @Update("UPDATE order_requirement SET status = #{to}, updated_at = now(), version = version + 1"
            + " WHERE id = #{id} AND status = #{from}")
    int updateRequirementStatus(@Param("id") UUID id, @Param("from") String from, @Param("to") String to);

    @DataScope(resource = Resource.ORDER_REQUIREMENT, perm = PermCode.ORDER_READ)
    @Select("SELECT count(*) FROM order_requirement WHERE order_id = #{orderId} AND status <> 'CANCELLED'")
    int countActiveRequirements(@Param("orderId") UUID orderId);

    @DataScope(resource = Resource.ORDER_REQUIREMENT, perm = PermCode.ORDER_READ)
    @Select("SELECT count(*) FROM order_requirement WHERE order_id = #{orderId} AND status = 'PENDING'")
    int countPendingRequirements(@Param("orderId") UUID orderId);
}
