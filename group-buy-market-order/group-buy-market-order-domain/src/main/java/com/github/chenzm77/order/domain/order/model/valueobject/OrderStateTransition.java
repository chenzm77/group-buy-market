package com.github.chenzm77.order.domain.order.model.valueobject;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;

/**
 * Result of attempting an idempotent order-state transition.
 * Application services publish downstream messages only when changed is true.
 */
public class OrderStateTransition {

    private final boolean changed;
    private final Order order;

    private OrderStateTransition(boolean changed, Order order) {
        this.changed = changed;
        this.order = order;
    }

    public static OrderStateTransition changed(Order order) {
        return new OrderStateTransition(true, order);
    }

    public static OrderStateTransition noChange(Order order) {
        return new OrderStateTransition(false, order);
    }

    public boolean isChanged() {
        return changed;
    }

    public Order getOrder() {
        return order;
    }
}
