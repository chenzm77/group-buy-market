package com.github.chenzm77.payment.domain.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

public interface OrderProvider {

    OrderInfo getOrderInfo(Long orderId);

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class OrderInfo {
        private Long orderId;
        private Long userId;
        private String orderType;
        private Long skuId;
        private Long amount;
        /** v2.1：订单权威应付金额（分），支付创建金额读取该值 */
        private Long payableAmount;
        private String status;
        private Long paymentDeadlineAt;
    }
}
