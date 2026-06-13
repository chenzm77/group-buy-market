package com.github.chenzm77.inventory.infrastructure.dao.po;

import lombok.Data;

@Data
public class StockLogPO {
    private Long id;
    private String bizKey;
    private String bizType;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
    private Long createTime;
}
