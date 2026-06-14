package com.github.chenzm77.order.domain.event;

import com.github.chenzm77.order.types.event.BaseEvent;
import lombok.Getter;

@Getter
public class OrderCreatedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long orderId;
    private final String orderType;
    private final Long userId;

    public OrderCreatedEvent(Long orderId, String orderType, Long userId) {
        super();
        this.orderId = orderId;
        this.orderType = orderType;
        this.userId = userId;
    }
}
