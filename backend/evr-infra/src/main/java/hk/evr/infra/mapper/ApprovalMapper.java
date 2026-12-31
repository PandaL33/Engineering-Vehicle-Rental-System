package hk.evr.infra.mapper;

import hk.evr.common.scope.NoDataScope;
import hk.evr.infra.db.entity.ApprovalInstanceRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.UUID;

/** 审批轮次表（订单级；T10/T11/T17/T17a 共用）。 */
@Mapper
@NoDataScope("審批輪次為訂單內部狀態載體，讀寫均由已校驗訂單可見性的服務層調用")
public interface ApprovalMapper {

    @Insert("INSERT INTO approval_instance (id, order_id, round_no, status, revision_sum, submitted_by,"
            + " submitted_at, change_summary) VALUES (#{id}, #{orderId}, #{roundNo}, #{status},"
            + " #{revisionSum}, #{submittedBy}, now(), #{changeSummary})")
    int insert(ApprovalInstanceRow row);

    @Select("SELECT * FROM approval_instance WHERE order_id = #{orderId} ORDER BY round_no DESC LIMIT 1")
    ApprovalInstanceRow latest(@Param("orderId") UUID orderId);

    @Select("SELECT COALESCE(max(round_no), 0) FROM approval_instance WHERE order_id = #{orderId}")
    int maxRound(@Param("orderId") UUID orderId);

    @Select("SELECT * FROM approval_instance WHERE order_id = #{orderId} AND round_no = #{roundNo}")
    ApprovalInstanceRow byRound(@Param("orderId") UUID orderId, @Param("roundNo") int roundNo);

    @Update("UPDATE approval_instance SET status = #{status}, completed_by = #{actor}, completed_at = now(),"
            + " reject_reason = #{reason} WHERE order_id = #{orderId} AND round_no = #{roundNo}"
            + " AND status = 'SUBMITTED'")
    int complete(@Param("orderId") UUID orderId, @Param("roundNo") int roundNo, @Param("status") String status,
                 @Param("reason") String reason, @Param("actor") UUID actor);

    @Update("UPDATE approval_instance SET status = 'VOIDED', completed_by = #{actor}, completed_at = now()"
            + " WHERE order_id = #{orderId} AND status IN ('SUBMITTED', 'APPROVED')")
    int voidSubmitted(@Param("orderId") UUID orderId, @Param("actor") UUID actor);

    /** T17：部門駁回關閉輪次；此輪可能已 T10 通過（APPROVED），故允許兩種在途狀態。 */
    @Update("UPDATE approval_instance SET status = #{status}, completed_by = #{actor}, completed_at = now(),"
            + " reject_reason = #{reason} WHERE order_id = #{orderId} AND round_no = #{roundNo}"
            + " AND status IN ('SUBMITTED', 'APPROVED')")
    int closeRound(@Param("orderId") UUID orderId, @Param("roundNo") int roundNo, @Param("status") String status,
                   @Param("reason") String reason, @Param("actor") UUID actor);
}
