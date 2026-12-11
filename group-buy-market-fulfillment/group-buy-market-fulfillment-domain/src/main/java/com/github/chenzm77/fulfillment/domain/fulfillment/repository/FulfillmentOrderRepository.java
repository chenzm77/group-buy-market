package com.github.chenzm77.fulfillment.domain.fulfillment.repository;

import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;

public interface FulfillmentOrderRepository {
    FulfillmentOrder findByOrderId(Long orderId);
    FulfillmentOrder lockByOrderId(Long orderId);
    java.util.List<FulfillmentOrder> list(String status, int limit, long offset);
    void saveIfAbsent(FulfillmentOrder order);
    void update(FulfillmentOrder order);
}
