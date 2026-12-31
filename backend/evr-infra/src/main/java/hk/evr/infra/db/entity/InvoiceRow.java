package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Invoice（一键开票，逐行深拷贝；审批通过取号，作废留号）。 */
@Getter
@Setter
@TableName("invoice")
public class InvoiceRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String invoiceNo;
    private Integer invoiceSeq;
    private UUID financeSoId;
    private UUID orderId;
    private UUID customerId;
    private String billingName;
    private String billingAddress;
    private String currency;
    private BigDecimal subtotal;
    private BigDecimal discountAmount;
    private BigDecimal taxAmount;
    private BigDecimal total;
    private LocalDate dueDate;
    private String status;
    private BigDecimal allocatedAmount;
    private BigDecimal creditedAmount;
    private OffsetDateTime issuedAt;
    private String voidReason;
    private UUID deptId;
    private UUID ownerDeptId;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;

    // 联表只读字段
    private transient String orderNo;
    private transient String soNo;
    private transient String customerName;
}
