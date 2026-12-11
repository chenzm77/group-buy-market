package com.github.chenzm77.fulfillment.app.integration.inbound.command;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CreateFulfillmentCommandMessage implements Serializable {
    private Long orderId;
    private Long userId;
    private Address addressSnapshot;
    private java.util.List<Item> items;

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
