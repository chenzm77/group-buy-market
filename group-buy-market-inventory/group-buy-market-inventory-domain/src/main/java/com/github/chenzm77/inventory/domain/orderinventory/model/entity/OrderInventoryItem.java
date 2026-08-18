package com.github.chenzm77.inventory.domain.orderinventory.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 订单库存明细（多 SKU；一单一 SPU、多 SKU） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderInventoryItem implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long orderInventoryId;
    private Long skuId;
    private Integer quantity;
    private Long createTime;
    private Long updateTime;
}
