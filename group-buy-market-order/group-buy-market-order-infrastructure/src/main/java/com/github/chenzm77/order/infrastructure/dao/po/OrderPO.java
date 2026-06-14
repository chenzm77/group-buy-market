package com.github.chenzm77.order.infrastructure.dao.po;

import lombok.Data;

@Data
public class OrderPO {
    private Long id;
    private String requestId;
    private Long userId;
    private String orderType;
    private Long spuId;
    private Long skuId;
    private Long activityId;
    private Long teamId;
    private Long teamMemberId;
    private Integer quantity;
    private Long amount;
    private Long addressId;
    private String status;
    private Long createTime;
    private Long updateTime;
}
