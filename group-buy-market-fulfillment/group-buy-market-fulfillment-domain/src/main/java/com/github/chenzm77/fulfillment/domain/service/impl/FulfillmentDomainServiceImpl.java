package com.github.chenzm77.fulfillment.domain.service.impl;

import com.github.chenzm77.fulfillment.domain.acl.OrderProvider;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;
import com.github.chenzm77.fulfillment.domain.fulfillment.repository.FulfillmentOrderRepository;
import com.github.chenzm77.fulfillment.domain.service.FulfillmentDomainService;
import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;

@Slf4j
@Service
public class FulfillmentDomainServiceImpl implements FulfillmentDomainService {

    @Resource
    private FulfillmentOrderRepository fulfillmentOrderRepository;
    @Resource
    private OrderProvider orderProvider;

    @Override
    public FulfillmentOrder createByOrder(Long orderId) {
        // 幂等
        FulfillmentOrder existing = fulfillmentOrderRepository.findByOrderId(orderId);
        if (existing != null) {
            log.debug("event=fulfillment.create.reused orderId={}", orderId);
            return existing;
        }
        // 查订单获取 userId + 地址
        OrderProvider.OrderInfo orderInfo = orderProvider.getOrderInfo(orderId);
        FulfillmentOrder order = FulfillmentOrder.create(orderId, orderInfo.getUserId(),
                "addressId=" + orderInfo.getAddressId());
        fulfillmentOrderRepository.save(order);
        log.info("event=fulfillment.created.staged orderId={}", orderId);
        return order;
    }

    @Override
    public FulfillmentOrder ship(Long orderId, String logisticsCompany, String logisticsNo) {
        FulfillmentOrder order = get(orderId);
        order.ship(logisticsCompany, logisticsNo);
        fulfillmentOrderRepository.update(order);
        log.info("event=fulfillment.ship.handled_in_tx orderId={}", orderId);
        return order;
    }

    @Override
    public FulfillmentOrder arrive(Long orderId) {
        FulfillmentOrder order = get(orderId);
        order.arrive();
        fulfillmentOrderRepository.update(order);
        log.info("event=fulfillment.arrive.handled_in_tx orderId={}", orderId);
        return order;
    }

    @Override
    public FulfillmentOrder receive(Long orderId) {
        FulfillmentOrder order = get(orderId);
        order.receive();
        fulfillmentOrderRepository.update(order);
        log.info("event=fulfillment.receive.handled_in_tx orderId={}", orderId);
        return order;
    }

    @Override
    public FulfillmentOrder refund(Long orderId) {
        FulfillmentOrder order = get(orderId);
        order.refund();
        fulfillmentOrderRepository.update(order);
        log.info("event=fulfillment.refund.handled_in_tx orderId={}", orderId);
        return order;
    }

    @Override
    public FulfillmentOrder get(Long orderId) {
        FulfillmentOrder order = fulfillmentOrderRepository.findByOrderId(orderId);
        log.debug("event=fulfillment.queried orderId={} found={}", orderId, order != null);
        if (order == null) {
            throw new AppException(
                    ResponseCode.FULFILLMENT_NOT_FOUND.getCode(),
                    ResponseCode.FULFILLMENT_NOT_FOUND.getInfo(),
                    ResponseCode.FULFILLMENT_NOT_FOUND.getCategory());
        }
        return order;
    }
}
