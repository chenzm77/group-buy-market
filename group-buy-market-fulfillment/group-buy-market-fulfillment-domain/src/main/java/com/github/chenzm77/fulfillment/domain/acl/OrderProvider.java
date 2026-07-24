package com.github.chenzm77.fulfillment.domain.acl;

import lombok.*;

public interface OrderProvider {
    OrderInfo getOrderInfo(Long orderId);

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class OrderInfo {
        private Long orderId;
        private Long userId;
        private String status;
        private Long addressId;
    }
}
