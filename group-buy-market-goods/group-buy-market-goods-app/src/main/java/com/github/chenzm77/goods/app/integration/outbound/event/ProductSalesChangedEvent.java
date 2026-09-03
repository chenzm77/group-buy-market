package com.github.chenzm77.goods.app.integration.outbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** SPU 销量投影已经变化；发送绝对值和版本号供 Search 抗重复、抗乱序更新。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSalesChangedEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Long effectiveSaleQuantity;
    private Long refundedQuantity;
    private Long netSaleQuantity;
    private Long projectionVersion;
}