package com.github.chenzm77.inventory.infrastructure.dao.po;

import lombok.Data;

@Data
public class OrderInventoryItemPO {
    private Long id;
    private Long orderInventoryId;
    private Long skuId;
    private Integer quantity;
    private Long createTime;
    private Long updateTime;
}
