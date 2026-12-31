package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.QuotationLineRow;
import hk.evr.infra.db.entity.QuotationRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** 报价單（§3.7：基于已审施工單生成，AP-8 单审）。 */
@Mapper
@DataScope(resource = Resource.QUOTATION, perm = PermCode.QUOTATION_READ)
public interface QuotationMapper {

    String VIEW = "SELECT q.*, o.order_no AS order_no, c.name AS customer_name FROM quotation q"
            + " JOIN rental_order o ON o.id = q.order_id"
            + " JOIN customer c ON c.id = o.customer_id ";

    @DataScope(resource = Resource.QUOTATION, perm = PermCode.QUOTATION_READ, alias = "q")
    @Select(VIEW + "WHERE q.id = #{id}")
    QuotationRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select(VIEW + "WHERE q.id = #{id}")
    QuotationRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.QUOTATION, perm = PermCode.QUOTATION_READ, alias = "q")
    @Select("<script>" + VIEW + "WHERE 1 = 1"
            + "<if test=\"status != null and status != ''\"> AND q.status = #{status}</if>"
            + "<if test=\"orderId != null\"> AND q.order_id = #{orderId}</if>"
            + " ORDER BY q.created_at DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<QuotationRow> search(@Param("status") String status, @Param("orderId") UUID orderId,
                              @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.QUOTATION, perm = PermCode.QUOTATION_READ, alias = "q")
    @Select("<script>SELECT count(*) FROM quotation q WHERE 1 = 1"
            + "<if test=\"status != null and status != ''\"> AND q.status = #{status}</if>"
            + "<if test=\"orderId != null\"> AND q.order_id = #{orderId}</if></script>")
    long count(@Param("status") String status, @Param("orderId") UUID orderId);

    @NoDataScope("報價建立由服務層校驗訂單可見性與施工單狀態後寫入")
    @Insert("INSERT INTO quotation (id, quote_no, order_id, currency, subtotal, discount_amount, total,"
            + " status, prepared_by, price_rule_snapshot_id, dept_id, owner_dept_id, created_by, updated_by)"
            + " VALUES (#{id}, #{quoteNo}, #{orderId}, #{currency}, #{subtotal}, #{discountAmount}, #{total},"
            + " #{status}, #{preparedBy}, #{priceRuleSnapshotId}, #{deptId}, #{ownerDeptId},"
            + " #{createdBy}, #{updatedBy})")
    int insert(QuotationRow row);

    @NoDataScope("報價行由服務層在單頭可見性校驗後寫入")
    @Insert("INSERT INTO quotation_line (id, quotation_id, line_no, item_type, description, qty, unit,"
            + " unit_price_snapshot, rule_snapshot, discount_amount, amount, source_type, source_id,"
            + " price_deviation_flag, created_by, updated_by)"
            + " VALUES (#{id}, #{quotationId}, #{lineNo}, #{itemType}, #{description}, #{qty}, #{unit},"
            + " #{unitPriceSnapshot}, CAST(#{ruleSnapshot} AS jsonb), #{discountAmount}, #{amount},"
            + " #{sourceType}, #{sourceId}, #{priceDeviationFlag}, #{createdBy}, #{updatedBy})")
    int insertLine(QuotationLineRow row);

    @NoDataScope("草稿編輯由服務層校驗可見性與 DRAFT 狀態後調用")
    @Update("UPDATE quotation SET subtotal = #{subtotal}, discount_amount = #{discountAmount},"
            + " total = #{total}, updated_at = now(), updated_by = #{updatedBy}, version = version + 1"
            + " WHERE id = #{id} AND version = #{version} AND status = 'DRAFT'")
    int updateHeader(QuotationRow row);

    @NoDataScope("草稿重建行由服務層校驗 DRAFT 狀態後執行")
    @org.apache.ibatis.annotations.Delete("DELETE FROM quotation_line WHERE quotation_id = #{quotationId}")
    int deleteLines(@Param("quotationId") UUID quotationId);

    @NoDataScope("按已校驗的報價單主鍵讀取行")
    @Select("SELECT * FROM quotation_line WHERE quotation_id = #{quotationId} ORDER BY line_no")
    List<QuotationLineRow> lines(@Param("quotationId") UUID quotationId);

    @NoDataScope("草稿行折扣調整由服務層校驗 DRAFT 狀態與合計後執行")
    @Update("UPDATE quotation_line SET discount_amount = #{discount}, amount = #{amount},"
            + " updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND quotation_id = #{quotationId}")
    int updateLine(@Param("id") UUID id, @Param("quotationId") UUID quotationId,
                   @Param("discount") BigDecimal discount, @Param("amount") BigDecimal amount,
                   @Param("actor") UUID actor);

    @NoDataScope("報價狀態由服務層校驗狀態機與歸屬後推進")
    @Update("UPDATE quotation SET status = #{to}, approved_by = #{actor}, approved_at = now(),"
            + " updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = #{from}")
    int updateStatus(@Param("id") UUID id, @Param("from") String from, @Param("to") String to,
                     @Param("actor") UUID actor);

    @NoDataScope("AP-8 通過由審批處理器按對象主鍵推進，歸屬已由 ActionGuard 校驗")
    @Update("UPDATE quotation SET status = 'APPROVED', approved_by = #{actor}, approved_at = now(),"
            + " updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = 'PENDING'")
    int markApproved(@Param("id") UUID id, @Param("actor") UUID actor);

    @NoDataScope("AP-8 駁回由審批處理器按對象主鍵推進，歸屬已由 ActionGuard 校驗")
    @Update("UPDATE quotation SET status = 'REJECTED', approved_by = #{actor}, approved_at = now(),"
            + " updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = 'PENDING'")
    int markRejected(@Param("id") UUID id, @Param("actor") UUID actor);

    @NoDataScope("按訂單取最新有效報價，服務層已校驗訂單可見性")
    @Select("SELECT * FROM quotation WHERE order_id = #{orderId} AND status IN ('DRAFT', 'PENDING', 'APPROVED')"
            + " ORDER BY created_at DESC LIMIT 1")
    QuotationRow latestActiveByOrder(@Param("orderId") UUID orderId);

    @NoDataScope("金額校驗按報價單主鍵讀取合計")
    @Select("SELECT total FROM quotation WHERE id = #{id}")
    BigDecimal totalOf(@Param("id") UUID id);
}
