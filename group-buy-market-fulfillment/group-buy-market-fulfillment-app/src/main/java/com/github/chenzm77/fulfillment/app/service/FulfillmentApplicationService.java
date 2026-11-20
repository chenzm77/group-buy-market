package com.github.chenzm77.fulfillment.app.service;

import com.github.chenzm77.fulfillment.api.v1_0_0.dto.*;
import com.github.chenzm77.fulfillment.app.integration.inbound.command.CreateFulfillmentCommandMessage;
import com.github.chenzm77.fulfillment.app.integration.inbound.command.ReceiveFulfillmentCommandMessage;
import com.github.chenzm77.fulfillment.app.integration.inbound.command.RefundFulfillmentCommandMessage;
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
    public void shipFulfillment(ShipFulfillmentCommandDTO request) {
        FulfillmentOrder order = fulfillmentDomainService.ship(
                request.getOrderId(), request.getLogisticsCompany(), request.getLogisticsNo());
        integrationMessagePublisher.publish(Constants.MqTopic.FULFILLMENT_EVENT, Constants.MqTag.FULFILLMENT_SHIPPED,
                new FulfillmentShippedEvent(order.getOrderId(),
                        order.getLogisticsCompany(), order.getLogisticsNo()),
                    String.valueOf(order.getOrderId()), "FulfillmentShipped:" + order.getOrderId(), String.valueOf(order.getOrderId()));
    }

    /** 管理员确认到货，成功后发布 FulfillmentArrived（精确 Tag，order 按 Tag 订阅） */
    @Transactional
    public void arriveFulfillment(ArriveFulfillmentCommandDTO request) {
        FulfillmentOrder order = fulfillmentDomainService.arrive(request.getOrderId());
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
    public void receiveFulfillmentLegacy(ReceiveFulfillmentCommandDTO request) {
        fulfillmentDomainService.receive(request.getOrderId());
    }

    @Transactional
    public void refundFulfillment(RefundFulfillmentCommandMessage request) {
        fulfillmentDomainService.refund(request.getOrderId());
    }

    public FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request) {
        FulfillmentOrder order = fulfillmentDomainService.get(request.getOrderId());
        return FulfillmentDTO.builder().id(order.getId()).orderId(order.getOrderId()).userId(order.getUserId())
                .addressSnapshot(order.getAddressSnapshot()).status(order.getStatus())
                .logisticsCompany(order.getLogisticsCompany()).logisticsNo(order.getLogisticsNo())
                .shipTime(order.getShipTime()).receiveTime(order.getReceiveTime())
                .createTime(order.getCreateTime()).updateTime(order.getUpdateTime()).build();
    }
}
