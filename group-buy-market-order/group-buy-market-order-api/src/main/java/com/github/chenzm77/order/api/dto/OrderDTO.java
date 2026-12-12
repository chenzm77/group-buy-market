package com.github.chenzm77.order.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.util.List;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private String orderNo;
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
    /** v2.1：权威应付金额（分），支付创建金额读取该值 */
    private Long payableAmount;
    private Long originalAmount;
    private Long activityDiscountAmount;
    private Long couponDiscountAmount;
    private Long addressId;
    private Long paymentDeadlineAt; // Unix 毫秒
    private String status;
    private String afterSalesStatus;
    private String systemRefundStatus;
    private Long createTime;
    private Long updateTime;
    /** 多 SKU 明细 */
    private List<OrderItemDTO> items;
}
