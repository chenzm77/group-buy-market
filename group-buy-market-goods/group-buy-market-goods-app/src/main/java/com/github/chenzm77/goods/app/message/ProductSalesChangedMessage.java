package com.github.chenzm77.goods.app.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 销量变化事实（发送 goods.event.topic:ProductSalesChanged，绝对值 + version 抗乱序） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSalesChangedMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Long effectiveSaleQuantity;
    private Long refundedQuantity;
    private Long netSaleQuantity;
    private Long projectionVersion;
}
