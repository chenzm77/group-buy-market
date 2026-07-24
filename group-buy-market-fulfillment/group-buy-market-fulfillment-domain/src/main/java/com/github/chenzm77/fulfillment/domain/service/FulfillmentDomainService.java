package com.github.chenzm77.fulfillment.domain.service;

import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;

public interface FulfillmentDomainService {
    FulfillmentOrder create(Long orderId, Long userId, String addressSnapshot);
    FulfillmentOrder ship(Long orderId, String logisticsCompany, String logisticsNo);
    FulfillmentOrder receive(Long orderId);
    FulfillmentOrder refund(Long orderId);
    FulfillmentOrder get(Long orderId);
}
