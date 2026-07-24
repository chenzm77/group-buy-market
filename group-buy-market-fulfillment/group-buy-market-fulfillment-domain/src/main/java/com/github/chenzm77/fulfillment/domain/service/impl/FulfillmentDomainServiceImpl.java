package com.github.chenzm77.fulfillment.domain.service.impl;

import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;
import com.github.chenzm77.fulfillment.domain.fulfillment.repository.FulfillmentOrderRepository;
import com.github.chenzm77.fulfillment.domain.service.FulfillmentDomainService;
import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
import com.github.chenzm77.fulfillment.types.exception.AppException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

@Service
public class FulfillmentDomainServiceImpl implements FulfillmentDomainService {

    @Resource
    private FulfillmentOrderRepository fulfillmentOrderRepository;

    @Override
    public FulfillmentOrder create(Long orderId, Long userId, String addressSnapshot) {
        FulfillmentOrder existing = fulfillmentOrderRepository.findByOrderId(orderId);
        if (existing != null) {
            return existing;
        }
        FulfillmentOrder order = FulfillmentOrder.create(orderId, userId, addressSnapshot);
        fulfillmentOrderRepository.save(order);
        return order;
    }

    @Override
    public FulfillmentOrder ship(Long orderId, String logisticsCompany, String logisticsNo) {
        FulfillmentOrder order = get(orderId);
        order.ship(logisticsCompany, logisticsNo);
        fulfillmentOrderRepository.update(order);
        return order;
    }

    @Override
    public FulfillmentOrder receive(Long orderId) {
        FulfillmentOrder order = get(orderId);
        order.receive();
        fulfillmentOrderRepository.update(order);
        return order;
    }

    @Override
    public FulfillmentOrder refund(Long orderId) {
        FulfillmentOrder order = get(orderId);
        order.refund();
        fulfillmentOrderRepository.update(order);
        return order;
    }

    @Override
    public FulfillmentOrder get(Long orderId) {
        FulfillmentOrder order = fulfillmentOrderRepository.findByOrderId(orderId);
        if (order == null) {
            throw new AppException(ResponseCode.FULFILLMENT_NOT_FOUND.getCode(), ResponseCode.FULFILLMENT_NOT_FOUND.getInfo());
        }
        return order;
    }
}
