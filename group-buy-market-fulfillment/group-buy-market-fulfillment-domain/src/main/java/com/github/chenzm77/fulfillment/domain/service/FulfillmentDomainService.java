package com.github.chenzm77.fulfillment.domain.service;

import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;

public interface FulfillmentDomainService {
    /** 创建履约单（幂等：按 orderId） */
    FulfillmentOrder createByOrder(Long orderId);
    /** 发货：WAIT_SHIP → SHIPPED */
    FulfillmentOrder ship(Long orderId, String logisticsCompany, String logisticsNo);
    /** 到货：SHIPPED → ARRIVED */
    FulfillmentOrder arrive(Long orderId);
    /** 收货：ARRIVED → RECEIVED */
    FulfillmentOrder receive(Long orderId);
    /** 退款 */
    FulfillmentOrder refund(Long orderId);
    /** 查询 */
    FulfillmentOrder get(Long orderId);
}
