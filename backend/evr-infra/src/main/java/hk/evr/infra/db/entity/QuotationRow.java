package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 报价單（基于已审施工單生成，AP-8 单审）。 */
@Getter
@Setter
@TableName("quotation")
public class QuotationRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String quoteNo;
    private UUID orderId;
    private String sapQuoteNo;
    private BigDecimal sapQuoteAmount;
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
    private transient String customerName;
}
