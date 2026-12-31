package hk.evr.infra.mapper;

import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.InvoiceLineRow;
import hk.evr.infra.db.entity.InvoiceRow;
import hk.evr.infra.db.entity.InvoiceSignatureRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.UUID;

/**
 * Invoice（§3.7 / AP-10）。
 *
 * <p>取号发生在审批通过（{@code allocate}），作废只改 status 不清号，
 * 因此号码序列连续、不跳号（AC-30）。
 */
@Mapper
@DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_READ)
public interface InvoiceMapper {

    String VIEW = "SELECT i.*, o.order_no AS order_no, f.so_no AS so_no, c.name AS customer_name FROM invoice i"
            + " JOIN rental_order o ON o.id = i.order_id"
            + " JOIN finance_sales_order f ON f.id = i.finance_so_id"
            + " JOIN customer c ON c.id = i.customer_id ";

    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_READ, alias = "i")
    @Select(VIEW + "WHERE i.id = #{id}")
    InvoiceRow selectScopedById(@Param("id") UUID id);

    @NoDataScope("ScopedRepository 判定 403/404")
    @Select(VIEW + "WHERE i.id = #{id}")
    InvoiceRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_READ, alias = "i")
    @Select("<script>" + VIEW + "WHERE 1 = 1"
            + "<if test=\"status != null and status != ''\"> AND i.status = #{status}</if>"
            + "<if test=\"orderId != null\"> AND i.order_id = #{orderId}</if>"
            + " ORDER BY i.created_at DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<InvoiceRow> search(@Param("status") String status, @Param("orderId") UUID orderId,
                            @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.INVOICE, perm = PermCode.INVOICE_READ, alias = "i")
    @Select("<script>SELECT count(*) FROM invoice i WHERE 1 = 1"
            + "<if test=\"status != null and status != ''\"> AND i.status = #{status}</if>"
            + "<if test=\"orderId != null\"> AND i.order_id = #{orderId}</if></script>")
    long count(@Param("status") String status, @Param("orderId") UUID orderId);

    @NoDataScope("開票由服務層校驗銷售訂單 APPROVED 與 NI-04 後寫入")
    @Insert("INSERT INTO invoice (id, finance_so_id, order_id, customer_id, billing_name, billing_address,"
            + " currency, subtotal, discount_amount, tax_amount, total, due_date, status, dept_id, owner_dept_id,"
            + " created_by, updated_by)"
            + " VALUES (#{id}, #{financeSoId}, #{orderId}, #{customerId}, #{billingName}, #{billingAddress},"
            + " #{currency}, #{subtotal}, #{discountAmount}, #{taxAmount}, #{total}, #{dueDate}, #{status},"
            + " #{deptId}, #{ownerDeptId}, #{createdBy}, #{updatedBy})")
    int insert(InvoiceRow row);

    @NoDataScope("發票行由服務層在單頭可見性校驗後深拷貝寫入")
    @Insert("INSERT INTO invoice_line (id, invoice_id, line_no, item_type, description, qty, unit,"
            + " unit_price_snapshot, rule_snapshot, discount_amount, amount, source_so_line_id,"
            + " created_by, updated_by)"
            + " VALUES (#{id}, #{invoiceId}, #{lineNo}, #{itemType}, #{description}, #{qty}, #{unit},"
            + " #{unitPriceSnapshot}, CAST(#{ruleSnapshot} AS jsonb), #{discountAmount}, #{amount},"
            + " #{sourceSoLineId}, #{createdBy}, #{updatedBy})")
    int insertLine(InvoiceLineRow row);

    @NoDataScope("按已校驗的發票主鍵讀取行")
    @Select("SELECT * FROM invoice_line WHERE invoice_id = #{invoiceId} ORDER BY line_no")
    List<InvoiceLineRow> lines(@Param("invoiceId") UUID invoiceId);

    @NoDataScope("簽名由服務層校驗可見性與版本後寫入")
    @Insert("INSERT INTO invoice_signature (id, invoice_id, invoice_version, signer_id, file_id, sign_hash)"
            + " VALUES (#{id}, #{invoiceId}, #{invoiceVersion}, #{signerId}, #{fileId}, #{signHash})")
    int insertSignature(InvoiceSignatureRow row);

    @NoDataScope("按已校驗的發票主鍵讀取簽名")
    @Select("SELECT * FROM invoice_signature WHERE invoice_id = #{invoiceId} ORDER BY signed_at DESC")
    List<InvoiceSignatureRow> signatures(@Param("invoiceId") UUID invoiceId);

    @NoDataScope("按已校驗的發票主鍵與版本讀取簽名")
    @Select("SELECT * FROM invoice_signature WHERE invoice_id = #{invoiceId} AND invoice_version = #{version}")
    InvoiceSignatureRow signatureOfVersion(@Param("invoiceId") UUID invoiceId, @Param("version") int version);

    @NoDataScope("發票狀態由服務層校驗狀態機與歸屬後推進")
    @Update("UPDATE invoice SET status = #{to}, updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE id = #{id} AND status = #{from} AND version = #{version}")
    int updateStatus(@Param("id") UUID id, @Param("from") String from, @Param("to") String to,
                     @Param("actor") UUID actor, @Param("version") int version);

    /** 审批通过取号：仅 PENDING_REVIEW → ISSUED 一次成功（并发第二个请求 0 行）。 */
    @NoDataScope("AP-10 通過由審批處理器按對象主鍵取號並推進，歸屬已由 ActionGuard 校驗")
    @Update("UPDATE invoice SET invoice_no = #{invoiceNo}, invoice_seq = #{seq}, status = 'ISSUED',"
            + " issued_at = now(), updated_at = now(), updated_by = #{actor}, version = version + 1"
            + " WHERE id = #{id} AND status = 'PENDING_REVIEW'")
    int issue(@Param("id") UUID id, @Param("invoiceNo") String invoiceNo, @Param("seq") int seq,
              @Param("actor") UUID actor);

    @NoDataScope("AP-10 駁回由審批處理器按對象主鍵回退為 DRAFT")
    @Update("UPDATE invoice SET status = 'DRAFT', updated_at = now(), updated_by = #{actor},"
            + " version = version + 1 WHERE id = #{id} AND status = 'PENDING_REVIEW'")
    int markRejected(@Param("id") UUID id, @Param("actor") UUID actor);

    @NoDataScope("作廢由服務層校驗 invoice:void 與狀態後執行，保留號碼")
    @Update("UPDATE invoice SET status = 'VOID', void_reason = #{reason}, updated_at = now(),"
            + " updated_by = #{actor}, version = version + 1 WHERE id = #{id} AND status = #{from}")
    int voidInvoice(@Param("id") UUID id, @Param("from") String from, @Param("reason") String reason,
                    @Param("actor") UUID actor);

    @NoDataScope("按銷售訂單查重由服務層校驗可見性後執行")
    @Select("SELECT count(*) FROM invoice WHERE finance_so_id = #{financeSoId} AND status <> 'VOID'")
    int countActiveByFinanceSo(@Param("financeSoId") UUID financeSoId);

    @NoDataScope("按訂單列出有效發票供開票預覽與 NI-04 校驗")
    @Select("SELECT * FROM invoice WHERE order_id = #{orderId} AND status <> 'VOID'")
    List<InvoiceRow> activeByOrder(@Param("orderId") UUID orderId);
}
