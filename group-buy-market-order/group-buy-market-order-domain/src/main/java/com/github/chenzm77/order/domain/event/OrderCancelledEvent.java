package com.github.chenzm77.order.domain.event;

import com.github.chenzm77.order.types.event.BaseEvent;
import lombok.Getter;

/** 通用订单通知事件：取消/支付/成团/履约等场景复用，通过 topic 区分语义 */
@Getter
public class OrderCancelledEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long orderId;
    private final String orderType;
    private final Long skuId;
    private final Long activityId;
    private final Long teamMemberId;
    private final Integer quantity;

    public OrderCancelledEvent(Long orderId, String orderType, Long skuId, Long activityId,
                               Long teamMemberId, Integer quantity) {
        super();
        this.orderId = orderId;
        this.orderType = orderType;
        this.skuId = skuId;
        this.activityId = activityId;
        this.teamMemberId = teamMemberId;
        this.quantity = quantity;
    }
}
