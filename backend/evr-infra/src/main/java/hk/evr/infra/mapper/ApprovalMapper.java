package hk.evr.infra.mapper;

import hk.evr.common.scope.NoDataScope;
import hk.evr.infra.db.entity.ApprovalInstanceRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.UUID;

/**
 * 审批实例（§3.8 / §6.2）。
 *
 * <p>实例是订单/单据的内部状态载体，读写一律由**已校验对象可见性**的服务层调用，
 * 因此不在 SQL 层再叠加数据范围（避免把会签计数按部门收窄，NB-01）。
 */
@Mapper
@NoDataScope("審批實例為訂單內部狀態載體，可見性由調用方（訂單/單據 scoped 讀）保證")
public interface ApprovalMapper {

    @Insert("INSERT INTO approval_instance (id, order_id, round_no, status, revision_sum, submitted_by,"
            + " submitted_at, change_summary, flow_code, flow_version, object_type, object_id, node_code,"
            + " mode, quorum, expected_task_count, repair_count)"
            + " VALUES (#{id}, #{orderId}, #{roundNo}, #{status}, #{revisionSum}, #{submittedBy}, now(),"
            + " #{changeSummary}, #{flowCode}, #{flowVersion}, #{objectType}, #{objectId}, #{nodeCode},"
            + " #{mode}, #{quorum}, #{expectedTaskCount}, #{repairCount})")
    int insert(ApprovalInstanceRow row);

    /** 串行化同一实例的推进（§6.2 关键保证：两个部门同时点通过）。 */
    @Select("SELECT * FROM approval_instance WHERE id = #{id} FOR UPDATE")
    ApprovalInstanceRow selectForUpdate(@Param("id") UUID id);

    @Select("SELECT * FROM approval_instance WHERE id = #{id}")
    ApprovalInstanceRow selectById(@Param("id") UUID id);

    /** R-2：在途 = PENDING ∪ ESCALATED；只看 PENDING 会在升级期间重复建实例。 */
    @Select("SELECT * FROM approval_instance WHERE object_type = #{objectType} AND object_id = #{objectId}"
            + " AND flow_code = #{flowCode} AND node_code = #{nodeCode}"
            + " AND status IN ('PENDING', 'ESCALATED') ORDER BY round_no DESC, submitted_at DESC LIMIT 1")
    ApprovalInstanceRow findInFlight(@Param("objectType") String objectType, @Param("objectId") UUID objectId,
                                     @Param("flowCode") String flowCode, @Param("nodeCode") String nodeCode);

    @Select("SELECT COALESCE(max(round_no), 0) FROM approval_instance WHERE order_id = #{orderId}")
    int maxRoundByOrder(@Param("orderId") UUID orderId);

    /** 单据对象维度轮次（AP-7～AP-10）：同对象同节点重提时递增。 */
    @Select("SELECT COALESCE(max(round_no), 0) FROM approval_instance WHERE object_type = #{objectType}"
            + " AND object_id = #{objectId} AND node_code = #{nodeCode}")
    int maxRoundByObject(@Param("objectType") String objectType, @Param("objectId") UUID objectId,
                         @Param("nodeCode") String nodeCode);

    @Select("SELECT * FROM approval_instance WHERE order_id = #{orderId}"
            + " ORDER BY round_no DESC, submitted_at DESC LIMIT 1")
    ApprovalInstanceRow latestByOrder(@Param("orderId") UUID orderId);

    @Select("SELECT * FROM approval_instance WHERE order_id = #{orderId} AND node_code = #{nodeCode}"
            + " ORDER BY round_no DESC, submitted_at DESC LIMIT 1")
    ApprovalInstanceRow latestByOrderAndNode(@Param("orderId") UUID orderId, @Param("nodeCode") String nodeCode);

    @Select("SELECT count(*) FROM approval_instance WHERE order_id = #{orderId}"
            + " AND status IN ('PENDING', 'ESCALATED')")
    int countInFlightByOrder(@Param("orderId") UUID orderId);

    /** 关闭实例（APPROVED / REJECTED），只允许从 PENDING 推进。 */
    @Update("UPDATE approval_instance SET status = #{status}, completed_by = #{actor}, completed_at = now(),"
            + " reject_reason = #{reason} WHERE id = #{id} AND status = 'PENDING'")
    int close(@Param("id") UUID id, @Param("status") String status, @Param("reason") String reason,
              @Param("actor") UUID actor);

    /** 缺签升级：PENDING → ESCALATED（NB-02：由独立事务调用）。 */
    @Update("UPDATE approval_instance SET status = 'ESCALATED', escalated_at = now(), completed_by = #{actor},"
            + " completed_at = now(), reject_reason = #{reason} WHERE id = #{id} AND status = 'PENDING'")
    int escalate(@Param("id") UUID id, @Param("reason") String reason, @Param("actor") UUID actor);

    /** NC-01 恢复：ESCALATED → PENDING；撞 uq_instance_open 说明已有其他在途实例（23505）。 */
    @Update("UPDATE approval_instance SET status = 'PENDING', completed_at = NULL, completed_by = NULL,"
            + " escalated_at = NULL WHERE id = #{id} AND status = 'ESCALATED'")
    int reopen(@Param("id") UUID id);

    @Update("UPDATE approval_instance SET repair_count = repair_count + 1 WHERE id = #{id}")
    int bumpRepairCount(@Param("id") UUID id);

    /** 取消订单：作废在途实例（PENDING/ESCALATED），旧轮保留审计。 */
    @Update("UPDATE approval_instance SET status = 'CANCELLED', completed_by = #{actor}, completed_at = now(),"
            + " reject_reason = #{reason} WHERE order_id = #{orderId} AND status IN ('PENDING', 'ESCALATED')")
    int cancelInFlightByOrder(@Param("orderId") UUID orderId, @Param("reason") String reason,
                              @Param("actor") UUID actor);
}
