package com.github.chenzm77.fulfillment.infrastructure.dao.po;

import lombok.Data;

@Data
public class FulfillmentOrderPO {
    private Long id;
    private Long orderId;
    private Long userId;
    private String addressSnapshot;
    private String itemsJson;
    private String status;
    private String logisticsCompany;
    private String logisticsNo;
    private Long shipTime;
    private Long receiveTime;
    private Long createTime;
    private Long updateTime;
}
