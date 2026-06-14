package com.github.chenzm77.order.app.service;

import com.github.chenzm77.order.api.dto.*;
import com.github.chenzm77.order.domain.event.DomainEventPublisher;
import com.github.chenzm77.order.domain.event.OrderCreatedEvent;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.service.OrderDomainService;
import com.github.chenzm77.order.domain.service.impl.OrderDomainServiceImpl;
import com.github.chenzm77.order.domain.strategy.OrderPlaceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
public class OrderApplicationService {

    @Resource
    private OrderDomainService orderDomainService;

    @Resource
    private DomainEventPublisher domainEventPublisher;

    @Resource
    private OrderDomainServiceImpl orderDomainServiceImpl;

    @Transactional
    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request) {
        OrderPlaceContext ctx = OrderPlaceContext.builder()
                .requestId(request.getRequestId()).userId(request.getUserId())
                .spuId(request.getSpuId()).skuId(request.getSkuId())
                .quantity(request.getQuantity()).amount(request.getAmount())
                .addressId(request.getAddressId())
                .orderType(request.getOrderType())
                .activityId(request.getActivityId()).teamId(request.getTeamId())
                .groupAction(request.getGroupAction()).build();

        Order order = orderDomainService.placeOrder(ctx);

        // 发送 15 分钟延时关单消息
        domainEventPublisher.sendDelayMessage(
                new OrderCreatedEvent(order.getId(), order.getOrderType(), order.getUserId()), 15 * 60);

        return CreateOrderResponseDTO.builder()
                .orderId(order.getId()).requestId(order.getRequestId())
                .orderType(order.getOrderType()).status(order.getStatus()).build();
    }

    public OrderDTO queryOrder(QueryOrderRequestDTO request) {
        Order order = orderDomainService.getOrder(request.getOrderId());
        return toOrderDTO(order);
    }

    @Transactional
    public void cancelOrder(CancelOrderCommandDTO request) {
        orderDomainService.cancelOrder(request.getOrderId(), request.getUserId());
    }

    @Transactional
    public void handlePaymentSuccess(Long orderId) {
        orderDomainService.handlePaymentSuccess(orderId);
    }

    @Transactional
    public void handleGroupSuccessForOrder(Long orderId) {
        orderDomainServiceImpl.markGroupSuccessForOrder(orderId);
    }

    @Transactional
    public void handleTeamTimeout(Long orderId) {
        orderDomainService.handleTeamTimeout(orderId);
    }

    @Transactional
    public void markShipped(Long orderId) {
        orderDomainService.markShipped(orderId);
    }

    @Transactional
    public void markReceived(Long orderId) {
        orderDomainService.markReceived(orderId);
    }

    @Transactional
    public void markRefundApplying(Long orderId) {
        orderDomainService.markRefundApplying(orderId);
    }

    @Transactional
    public void markRefunding(Long orderId) {
        orderDomainService.markRefunding(orderId);
    }

    @Transactional
    public void markRefunded(Long orderId) {
        orderDomainService.markRefunded(orderId);
    }

    private OrderDTO toOrderDTO(Order o) {
        return OrderDTO.builder()
                .orderId(o.getId()).requestId(o.getRequestId()).userId(o.getUserId())
                .orderType(o.getOrderType()).spuId(o.getSpuId()).skuId(o.getSkuId())
                .activityId(o.getActivityId()).teamId(o.getTeamId()).teamMemberId(o.getTeamMemberId())
                .quantity(o.getQuantity()).amount(o.getAmount()).addressId(o.getAddressId())
                .status(o.getStatus()).createTime(o.getCreateTime()).updateTime(o.getUpdateTime())
                .build();
    }
}
