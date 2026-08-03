package com.github.chenzm77.order.app.service;

import com.github.chenzm77.groupbuy.api.dto.CancelGroupMemberCommandDTO;
import com.github.chenzm77.groupbuy.api.dto.GroupMemberPaidCommandDTO;
import com.github.chenzm77.inventory.api.dto.ConfirmInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.ReleaseInventoryCommandDTO;
import com.github.chenzm77.order.api.dto.*;
import com.github.chenzm77.order.domain.event.DomainEventPublisher;
import com.github.chenzm77.order.domain.event.OrderCancelledEvent;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.service.OrderDomainService;
import com.github.chenzm77.order.domain.strategy.OrderPlaceContext;
import com.github.chenzm77.order.types.common.Constants;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
public class OrderApplicationService {

    @Resource
    private OrderDomainService orderDomainService;

    @Resource
    private DomainEventPublisher domainEventPublisher;

    @Transactional
    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request, Long userId) {
        OrderPlaceContext ctx = OrderPlaceContext
                .builder()
                .requestId(request.getRequestId())
                .userId(userId)
                .spuId(request.getSpuId())
                .skuId(request.getSkuId())
                .quantity(request.getQuantity())
                .amount(request.getAmount())
                .addressId(request.getAddressId())
                .orderType(request.getOrderType())
                .activityId(request.getActivityId())
                .teamId(request.getTeamId())
                .groupAction(request.getGroupAction())
                .build();

        Order order = orderDomainService.placeOrder(ctx);

        // 15 分钟延时关单
        domainEventPublisher.sendDelayMessage(Constants.MqTopic.ORDER_DELAY_CANCEL,
                new OrderCancelledEvent(order.getId(),
                        order.getOrderType(),
                        order.getSkuId(),
                        order.getActivityId(),
                        order.getTeamMemberId(),
                        order.getQuantity()),
                15 * 60);

        return CreateOrderResponseDTO.builder()
                .orderId(order.getId()).requestId(order.getRequestId())
                .orderType(order.getOrderType()).status(order.getStatus()).build();
    }

    public OrderDTO queryOrder(Long orderId) {
        Order order = orderDomainService.getOrder(orderId);
        return toOrderDTO(order);
    }

    @Transactional
    public void cancelOrder(Long orderId, Long userId) {
        Order order = orderDomainService.cancelOrder(orderId, userId);

        // MQ：释放库存（inventory 消费 ReleaseInventoryCommand）
        domainEventPublisher.publish(Constants.MqTopic.INVENTORY_RELEASE,
                ReleaseInventoryCommandDTO.builder()
                        .orderId(order.getId())
                        .skuId(order.getSkuId())
                        .activityId(order.getActivityId())
                        .quantity(order.getQuantity())
                        .build()
        );

        // MQ：拼团订单取消团成员（groupbuy 消费 CancelGroupMemberCommand）
        if (order.isGroupBuy() && order.getTeamMemberId() != null) {
            domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_MEMBER_CANCEL,
                    CancelGroupMemberCommandDTO.builder()
                            .teamMemberId(order.getTeamMemberId())
                            .build());
        }
    }

    @Transactional
    public void handlePaymentSuccess(Long orderId) {
        Order order = orderDomainService.handlePaymentSuccess(orderId);

        if (order.isGroupBuy()) {
            // 拼团：通知拼团服务 memberPaid
            domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_MEMBER_PAID,
                    GroupMemberPaidCommandDTO.builder()
                            .teamMemberId(order.getTeamMemberId())
                            .orderId(order.getId())
                            .build());
        } else {
            // 普通订单：确认库存 + 创建履约单
            domainEventPublisher.publish(Constants.MqTopic.INVENTORY_CONFIRM,
                    ConfirmInventoryCommandDTO.builder()
                            .orderId(order.getId())
                            .skuId(order.getSkuId())
                            .activityId(order.getActivityId())
                            .quantity(order.getQuantity())
                            .build());
            domainEventPublisher.publish(Constants.MqTopic.FULFILLMENT_CREATE,
                    new OrderCancelledEvent(order.getId(),
                            order.getOrderType(),
                            order.getSkuId(),
                            order.getActivityId(),
                            order.getTeamMemberId(),
                            order.getQuantity()));
        }
    }

    @Transactional
    public void handleGroupSuccessForOrder(Long orderId) {
        orderDomainService.handleGroupSuccessForOrder(orderId);
        Order order = orderDomainService.getOrder(orderId);

        // 确认库存
        domainEventPublisher.publish(Constants.MqTopic.INVENTORY_CONFIRM,
                ConfirmInventoryCommandDTO.builder()
                        .orderId(order.getId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).quantity(order.getQuantity()).build());
        // 创建履约单
        domainEventPublisher.publish(Constants.MqTopic.FULFILLMENT_CREATE,
                new OrderCancelledEvent(order.getId(), order.getOrderType(),
                        order.getSkuId(), order.getActivityId(),
                        order.getTeamMemberId(), order.getQuantity()));
    }

    @Transactional
    public void handleTimeoutCancel(Long orderId) {
        Order order = orderDomainService.getOrder(orderId);
        orderDomainService.handleTeamTimeout(orderId);

        // 释放库存
        domainEventPublisher.publish(Constants.MqTopic.INVENTORY_RELEASE,
                ReleaseInventoryCommandDTO.builder()
                        .orderId(order.getId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).quantity(order.getQuantity()).build());

        // 拼团订单取消团成员
        if (order.isGroupBuy() && order.getTeamMemberId() != null) {
            domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_MEMBER_CANCEL,
                    CancelGroupMemberCommandDTO.builder()
                            .teamMemberId(order.getTeamMemberId()).build());
        }
    }

    @Transactional
    public void markShipped(Long orderId) {
        orderDomainService.markShipped(orderId);
    }

    @Transactional
    public void markArrived(Long orderId) {
        orderDomainService.markArrived(orderId);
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
    public void markRefundRejected(Long orderId) {
        orderDomainService.markRefundRejected(orderId);
    }

    @Transactional
    public void markRefunded(Long orderId) {
        orderDomainService.markRefunded(orderId);
    }

    /** 退款成功后由订单服务统一中转库存和拼团 */
    @Transactional
    public void handleRefundSucceeded(Long orderId) {
        orderDomainService.markRefunded(orderId);
        Order order = orderDomainService.getOrder(orderId);
        // 通知库存服务退款
        domainEventPublisher.publish(Constants.MqTopic.INVENTORY_REFUND,
                com.github.chenzm77.inventory.api.dto.RefundInventoryCommandDTO.builder()
                        .refundId(String.valueOf(orderId)).orderId(order.getId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).quantity(order.getQuantity()).build());
        // 拼团订单通知拼团服务
        if (order.isGroupBuy() && order.getTeamMemberId() != null) {
            domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_MEMBER_REFUND,
                    CancelGroupMemberCommandDTO.builder().teamMemberId(order.getTeamMemberId()).build());
        }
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
