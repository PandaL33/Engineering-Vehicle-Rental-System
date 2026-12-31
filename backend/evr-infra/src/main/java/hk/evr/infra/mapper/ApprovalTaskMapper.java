package hk.evr.infra.mapper;

import hk.evr.common.scope.NoDataScope;
import hk.evr.infra.db.entity.ApprovalCountsRow;
import hk.evr.infra.db.entity.ApprovalInboxRow;
import hk.evr.infra.db.entity.ApprovalTaskRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.UUID;

/**
 * 审批任务（§3.8 / §6.2）。
 *
 * <p>归属校验是**动作语义**（assignee_id = 当前操作者，或 ADMIN 代审 + 原因），
 * 由 {@code ActionGuard} 与 Service 共用同一口径（NI-02），SQL 层不叠加数据范围，
 * 否则会与"代审"打架（v1.2 事故：Guard 放行、Service 用 ctx.userId 二次校验挡死）。
 */
@Mapper
@NoDataScope("審批任務按 assignee/狀態三元條件取行，歸屬判定由 ActionGuard 與 Service 共用")
public interface ApprovalTaskMapper {

    String VIEW = "SELECT t.id, t.instance_id, i.order_id, o.order_no, t.node_code, t.dept_code,"
            + " t.assignee_id, t.original_assignee_id, t.status, t.is_proxy, t.proxy_reason, t.sla_due_at,"
            + " t.decided_at, t.decision_note, t.created_at, i.mode, i.status AS instance_status, i.round_no,"
            + " i.expected_task_count"
            + " FROM approval_task t JOIN approval_instance i ON i.id = t.instance_id"
            + " LEFT JOIN rental_order o ON o.id = i.order_id ";

    @Insert("INSERT INTO approval_task (id, instance_id, node_code, dept_code, assignee_id,"
            + " original_assignee_id, status, sla_due_at, created_by, updated_by)"
            + " VALUES (#{id}, #{instanceId}, #{nodeCode}, #{deptCode}, #{assigneeId}, #{originalAssigneeId},"
            + " 'PENDING', #{slaDueAt}, #{createdBy}, #{updatedBy})")
    int insert(ApprovalTaskRow row);

    @Select("SELECT * FROM approval_task WHERE id = #{id}")
    ApprovalTaskRow selectRawById(@Param("id") UUID id);

    /** 我的待办（F-1503）：只返回 assignee_id = 本人 的 PENDING 任务（SELF）。 */
    @Select(VIEW + "WHERE t.assignee_id = #{assignee} AND t.status = 'PENDING'"
            + " ORDER BY t.sla_due_at NULLS LAST, t.created_at LIMIT #{limit}")
    List<ApprovalInboxRow> inbox(@Param("assignee") UUID assignee, @Param("limit") int limit);

    @Select(VIEW + "WHERE t.instance_id = #{instanceId} ORDER BY t.dept_code, t.created_at")
    List<ApprovalInboxRow> byInstance(@Param("instanceId") UUID instanceId);

    /** B-05 / NC-03 唯一计数口径（EXPIRED 不计入 alive）。 */
    @Select("SELECT count(*) FILTER (WHERE status = 'APPROVED') AS approved,"
            + " count(*) FILTER (WHERE status IN ('APPROVED', 'PENDING', 'REJECTED')) AS alive,"
            + " count(*) FILTER (WHERE status = 'EXPIRED') AS expired,"
            + " count(*) AS total FROM approval_task WHERE instance_id = #{instanceId}")
    ApprovalCountsRow countByInstance(@Param("instanceId") UUID instanceId);

    /** 同一任务只生效一次（并发下第二个请求影响 0 行 → 409）。 */
    @Update("UPDATE approval_task SET status = #{status}, decision_note = #{note}, decided_at = now(),"
            + " decided_ip = #{ip}, decided_device = #{device}, is_proxy = #{proxy},"
            + " proxy_reason = #{proxyReason}, updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE id = #{id} AND status = 'PENDING'")
    int decideIfPending(@Param("id") UUID id, @Param("status") String status, @Param("note") String note,
                        @Param("actor") UUID actor, @Param("proxy") boolean proxy,
                        @Param("proxyReason") String proxyReason, @Param("ip") String ip,
                        @Param("device") String device);

    /** NB-04/NC-05：驳回只作废 PENDING，保留 APPROVED/REJECTED 的审批事实。 */
    @Update("UPDATE approval_task SET status = 'VOIDED', updated_at = now(), version = version + 1"
            + " WHERE instance_id = #{instanceId} AND status = 'PENDING'")
    int voidPendingOf(@Param("instanceId") UUID instanceId);

    /** NC-01：需要重派的失联任务（超时或审批人已停用）。 */
    @Select("SELECT t.* FROM approval_task t JOIN app_user u ON u.id = t.assignee_id"
            + " WHERE t.instance_id = #{instanceId} AND (t.status = 'EXPIRED' OR u.status <> 'ACTIVE')")
    List<ApprovalTaskRow> findExpiredOrOrphan(@Param("instanceId") UUID instanceId);

    @Update("UPDATE approval_task SET assignee_id = #{newAssignee}, original_assignee_id = #{original},"
            + " status = 'PENDING', escalated_at = NULL, notified_at = NULL,"
            + " sla_due_at = now() + make_interval(hours => #{slaHours}), updated_at = now(),"
            + " updated_by = #{actor}, version = version + 1 WHERE id = #{id}"
            + " AND status IN ('PENDING', 'EXPIRED')")
    int reassign(@Param("id") UUID id, @Param("newAssignee") UUID newAssignee, @Param("original") UUID original,
                 @Param("slaHours") int slaHours, @Param("actor") UUID actor);

    /**
     * M-21：SLA 用 DB 扫描（不依赖 Redis 单点）；超时即 EXPIRED。
     * {@code notified_at IS NULL} 保证同一条任务只被扫描推进一次（避免重复升级/重复通知），
     * 重派（{@link #reassign}）会清空该列，使新一轮 SLA 重新计时。
     */
    @Select("UPDATE approval_task SET status = 'EXPIRED', escalated_at = now(), notified_at = now(),"
            + " updated_at = now(), version = version + 1"
            + " WHERE status = 'PENDING' AND sla_due_at IS NOT NULL"
            + " AND sla_due_at < now() AND notified_at IS NULL RETURNING instance_id")
    List<UUID> expireOverdue();

    @Select("SELECT count(*) FROM approval_task WHERE instance_id = #{instanceId} AND dept_code = #{deptCode}"
            + " AND status <> 'VOIDED'")
    int countByDept(@Param("instanceId") UUID instanceId, @Param("deptCode") String deptCode);

    /** 部門執行記錄反查審批任務（approval_task_id 為空時的兜底：按實例+部門取最新一條）。 */
    @Select("SELECT * FROM approval_task WHERE instance_id = #{instanceId} AND dept_code = #{deptCode}"
            + " AND status <> 'VOIDED' ORDER BY created_at DESC LIMIT 1")
    ApprovalTaskRow selectByInstanceAndDept(@Param("instanceId") UUID instanceId,
                                            @Param("deptCode") String deptCode);
}
