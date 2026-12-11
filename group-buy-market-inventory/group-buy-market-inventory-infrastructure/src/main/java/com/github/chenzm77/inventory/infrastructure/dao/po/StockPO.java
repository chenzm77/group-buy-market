package com.github.chenzm77.inventory.infrastructure.dao.po;

import lombok.Data;

@Data
public class StockPO {
    private Long skuId;
    private Integer totalStock;
    private Integer availableStock;
    private Integer lockedStock;
    private Integer soldStock;
    private Integer unavailableStock;
    private Long createTime;
    private Long updateTime;
}
