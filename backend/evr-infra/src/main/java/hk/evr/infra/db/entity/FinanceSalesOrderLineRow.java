package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 销售订单行（报价行 1:1 深拷贝）。 */
@Getter
@Setter
@TableName("finance_sales_order_line")
public class FinanceSalesOrderLineRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID financeSoId;
    private UUID quotationLineId;
    private Integer lineNo;
    private String itemType;
    private String description;
    private BigDecimal qty;
    private String unit;
    private BigDecimal unitPriceSnapshot;
    private String ruleSnapshot;
    private BigDecimal discountAmount;
    private BigDecimal amount;
    private String sourceType;
    private UUID sourceId;
    private Boolean priceDeviationFlag;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
