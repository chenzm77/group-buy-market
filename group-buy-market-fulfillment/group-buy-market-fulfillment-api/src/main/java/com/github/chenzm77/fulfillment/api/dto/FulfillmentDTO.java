package com.github.chenzm77.fulfillment.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FulfillmentDTO implements Serializable {
    private Long id;
    private Long orderId;
    private Long userId;
    private Address addressSnapshot;
    private java.util.List<Item> items;
    private String status;
    private String logisticsCompany;
    private String logisticsNo;
    private Long shipTime;
    private Long receiveTime;
    private Long createTime;
    private Long updateTime;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Address implements Serializable {
        private String receiverName;
        private String receiverPhone;
        private String province;
        private String city;
        private String district;
        private String detailAddress;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item implements Serializable {
        private Long skuId;
        private Integer quantity;
    }
}
