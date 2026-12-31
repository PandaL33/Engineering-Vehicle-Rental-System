package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Invoice 行（销售订单行 1:1 深拷贝，不重算）。 */
@Getter
@Setter
@TableName("invoice_line")
public class InvoiceLineRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID invoiceId;
    private Integer lineNo;
    private String itemType;
    private String description;
    private BigDecimal qty;
    private String unit;
    private BigDecimal unitPriceSnapshot;
    private String ruleSnapshot;
    private BigDecimal discountAmount;
    private BigDecimal amount;
    private UUID sourceSoLineId;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
