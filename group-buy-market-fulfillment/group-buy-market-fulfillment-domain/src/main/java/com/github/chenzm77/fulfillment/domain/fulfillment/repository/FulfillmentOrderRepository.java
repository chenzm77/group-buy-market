package com.github.chenzm77.fulfillment.domain.fulfillment.repository;

import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;

public interface FulfillmentOrderRepository {
    FulfillmentOrder findByOrderId(Long orderId);
    void save(FulfillmentOrder order);
    void update(FulfillmentOrder order);
}
