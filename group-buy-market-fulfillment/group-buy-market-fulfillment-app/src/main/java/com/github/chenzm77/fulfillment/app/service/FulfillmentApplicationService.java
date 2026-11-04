package com.github.chenzm77.fulfillment.app.service;

import com.github.chenzm77.fulfillment.app.integration.inbound.command.CreateFulfillmentCommandMessage;
import com.github.chenzm77.fulfillment.app.integration.inbound.command.ReceiveFulfillmentCommandMessage;
import com.github.chenzm77.fulfillment.app.integration.outbound.event.FulfillmentArrivedEvent;
import com.github.chenzm77.fulfillment.app.integration.outbound.event.FulfillmentShippedEvent;
import com.github.chenzm77.fulfillment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;
import com.github.chenzm77.fulfillment.domain.service.FulfillmentDomainService;
import com.github.chenzm77.fulfillment.types.common.Constants;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FulfillmentApplicationService {

    @Resource
    private FulfillmentDomainService fulfillmentDomainService;
    @Resource
    private IntegrationMessagePublisher integrationMessagePublisher;

    /** v2.0：通过 MQ Command 创建履约单 */
    @Transactional
    public void createFulfillment(CreateFulfillmentCommandMessage command) {
        fulfillmentDomainService.createByOrder(command.getOrderId());
    }

    /** 管理员发货，成功后发布 FulfillmentShipped（精确 Tag，order 按 Tag 订阅） */
    @Transactional
    public void shipFulfillment(Long orderId, String logisticsCompany, String logisticsNo) {
        FulfillmentOrder order = fulfillmentDomainService.ship(
                orderId, logisticsCompany, logisticsNo);
        integrationMessagePublisher.publish(Constants.MqTopic.FULFILLMENT_EVENT, Constants.MqTag.FULFILLMENT_SHIPPED,
                new FulfillmentShippedEvent(order.getOrderId(),
                        order.getLogisticsCompany(), order.getLogisticsNo()),
                    String.valueOf(order.getOrderId()), "FulfillmentShipped:" + order.getOrderId(), String.valueOf(order.getOrderId()));
    }

    /** 管理员确认到货，成功后发布 FulfillmentArrived（精确 Tag，order 按 Tag 订阅） */
    @Transactional
    public void arriveFulfillment(Long orderId) {
        FulfillmentOrder order = fulfillmentDomainService.arrive(orderId);
        integrationMessagePublisher.publish(Constants.MqTopic.FULFILLMENT_EVENT, Constants.MqTag.FULFILLMENT_ARRIVED,
                new FulfillmentArrivedEvent(order.getOrderId()),
                    String.valueOf(order.getOrderId()), "FulfillmentArrived:" + order.getOrderId(), String.valueOf(order.getOrderId()));
    }

    /** v2.0：通过 MQ Command 确认收货（ARRIVED → RECEIVED） */
    @Transactional
    public void receiveFulfillment(ReceiveFulfillmentCommandMessage command) {
        fulfillmentDomainService.receive(command.getOrderId());
    }

    /** @deprecated RPC 保留但标记废弃 */
    @Deprecated
    @Transactional
    public void receiveFulfillmentLegacy(Long orderId) {
        fulfillmentDomainService.receive(orderId);
    }

    @Transactional
    public void refundFulfillment(Long orderId) {
        fulfillmentDomainService.refund(orderId);
    }

    public FulfillmentOrder queryFulfillment(Long orderId) {
        FulfillmentOrder order = fulfillmentDomainService.get(orderId);
        return order;
    }
}
