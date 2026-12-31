package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.FinanceSalesOrderLineRow;
import hk.evr.infra.db.entity.FinanceSalesOrderRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.UUID;

/** 财务销售订单（§3.7：报价通过后深拷贝，AP-9 审金额差异为 0）。 */
@Mapper
@DataScope(resource = Resource.FINANCE_SALES_ORDER, perm = PermCode.FIN_SO_READ)
public interface FinanceSalesOrderMapper {

    String VIEW = "SELECT f.*, o.order_no AS order_no, q.quote_no AS quote_no, c.name AS customer_name"
            + " FROM finance_sales_order f"
            + " JOIN rental_order o ON o.id = f.order_id"
            + " JOIN quotation q ON q.id = f.quotation_id"
            + " JOIN customer c ON c.id = o.customer_id ";

    @DataScope(resource = Resource.FINANCE_SALES_ORDER, perm = PermCode.FIN_SO_READ, alias = "f")
    @Select(VIEW + "WHERE f.id = #{id}")
    FinanceSalesOrderRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select(VIEW + "WHERE f.id = #{id}")
    FinanceSalesOrderRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.FINANCE_SALES_ORDER, perm = PermCode.FIN_SO_READ, alias = "f")
    @Select("<script>" + VIEW + "WHERE 1 = 1"
            + "<if test=\"status != null and status != ''\"> AND f.status = #{status}</if>"
            + "<if test=\"orderId != null\"> AND f.order_id = #{orderId}</if>"
            + " ORDER BY f.created_at DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<FinanceSalesOrderRow> search(@Param("status") String status, @Param("orderId") UUID orderId,
                                      @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.FINANCE_SALES_ORDER, perm = PermCode.FIN_SO_READ, alias = "f")
    @Select("<script>SELECT count(*) FROM finance_sales_order f WHERE 1 = 1"
            + "<if test=\"status != null and status != ''\"> AND f.status = #{status}</if>"
            + "<if test=\"orderId != null\"> AND f.order_id = #{orderId}</if></script>")
    long count(@Param("status") String status, @Param("orderId") UUID orderId);

    @NoDataScope("銷售訂單建立由服務層校驗報價 APPROVED 後寫入")
    @Insert("INSERT INTO finance_sales_order (id, so_no, order_id, quotation_id, currency, subtotal,"
            + " discount_amount, total, status, prepared_by, price_rule_snapshot_id, dept_id, owner_dept_id,"
            + " created_by, updated_by)"
            + " VALUES (#{id}, #{soNo}, #{orderId}, #{quotationId}, #{currency}, #{subtotal}, #{discountAmount},"
            + " #{total}, #{status}, #{preparedBy}, #{priceRuleSnapshotId}, #{deptId}, #{ownerDeptId},"
            + " #{createdBy}, #{updatedBy})")
    int insert(FinanceSalesOrderRow row);

    @NoDataScope("銷售訂單行由服務層在單頭可見性校驗後深拷貝寫入")
    @Insert("INSERT INTO finance_sales_order_line (id, finance_so_id, quotation_line_id, line_no, item_type,"
            + " description, qty, unit, unit_price_snapshot, rule_snapshot, discount_amount, amount, source_type,"
            + " source_id, price_deviation_flag, created_by, updated_by)"
            + " VALUES (#{id}, #{financeSoId}, #{quotationLineId}, #{lineNo}, #{itemType}, #{description},"
            + " #{qty}, #{unit}, #{unitPriceSnapshot}, CAST(#{ruleSnapshot} AS jsonb), #{discountAmount},"
            + " #{amount}, #{sourceType}, #{sourceId}, #{priceDeviationFlag}, #{createdBy}, #{updatedBy})")
    int insertLine(FinanceSalesOrderLineRow row);

    @NoDataScope("按已校驗的銷售訂單主鍵讀取行")
    @Select("SELECT * FROM finance_sales_order_line WHERE finance_so_id = #{financeSoId} ORDER BY line_no")
    List<FinanceSalesOrderLineRow> lines(@Param("financeSoId") UUID financeSoId);

    @NoDataScope("銷售訂單狀態由服務層校驗狀態機與歸屬後推進")
    @Update("UPDATE finance_sales_order SET status = #{to}, approved_by = #{actor}, approved_at = now(),"
            + " updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = #{from}")
    int updateStatus(@Param("id") UUID id, @Param("from") String from, @Param("to") String to,
                     @Param("actor") UUID actor);

    @NoDataScope("AP-9 通過由審批處理器按對象主鍵推進，歸屬已由 ActionGuard 校驗")
    @Update("UPDATE finance_sales_order SET status = 'APPROVED', approved_by = #{actor}, approved_at = now(),"
            + " updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = 'PENDING'")
    int markApproved(@Param("id") UUID id, @Param("actor") UUID actor);

    @NoDataScope("AP-9 駁回由審批處理器按對象主鍵推進，歸屬已由 ActionGuard 校驗")
    @Update("UPDATE finance_sales_order SET status = 'REJECTED', approved_by = #{actor}, approved_at = now(),"
            + " updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = 'PENDING'")
    int markRejected(@Param("id") UUID id, @Param("actor") UUID actor);

    @NoDataScope("按報價單查重由服務層校驗可見性後執行")
    @Select("SELECT count(*) FROM finance_sales_order WHERE quotation_id = #{quotationId} AND status <> 'VOID'")
    int countActiveByQuotation(@Param("quotationId") UUID quotationId);

    @NoDataScope("開票對賬需按訂單取最新銷售訂單，服務層已校驗訂單可見性")
    @Select("SELECT * FROM finance_sales_order WHERE order_id = #{orderId} AND status <> 'VOID'"
            + " ORDER BY created_at DESC LIMIT 1")
    FinanceSalesOrderRow latestByOrder(@Param("orderId") UUID orderId);
}
