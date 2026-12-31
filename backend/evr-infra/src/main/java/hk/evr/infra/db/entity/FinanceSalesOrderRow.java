package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 财务销售订单（报价通过后深拷贝生成，AP-9 审金额差异为 0）。 */
@Getter
@Setter
@TableName("finance_sales_order")
public class FinanceSalesOrderRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String soNo;
    private UUID orderId;
    private UUID quotationId;
    private String currency;
    private BigDecimal subtotal;
    private BigDecimal discountAmount;
    private BigDecimal total;
    private String status;
    private UUID preparedBy;
    private UUID approvedBy;
    private OffsetDateTime approvedAt;
    private UUID priceRuleSnapshotId;
    private UUID deptId;
    private UUID ownerDeptId;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;

    // 联表只读字段
    private transient String orderNo;
    private transient String quoteNo;
    private transient String customerName;
}
