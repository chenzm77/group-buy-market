package com.github.chenzm77.order.app.service;

import com.github.chenzm77.order.api.dto.*;
import com.github.chenzm77.order.domain.event.DomainEventPublisher;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.service.OrderDomainService;
import com.github.chenzm77.order.app.message.CancelGroupMemberMessage;
import com.github.chenzm77.order.app.message.ConfirmInventoryMessage;
import com.github.chenzm77.order.app.message.CreateFulfillmentMessage;
import com.github.chenzm77.order.app.message.CreateSystemRefundCommand;
import com.github.chenzm77.order.app.message.MarkGroupMemberPaidMessage;
import com.github.chenzm77.order.app.message.OrderReadyToShipMessage;
import com.github.chenzm77.order.app.message.OrderRefundedMessage;
import com.github.chenzm77.order.app.message.ReceiveFulfillmentMessage;
import com.github.chenzm77.order.app.message.RefundFulfillmentMessage;
import com.github.chenzm77.order.app.message.RefundGroupMemberMessage;
import com.github.chenzm77.order.app.message.RefundInventoryMessage;
import com.github.chenzm77.order.app.message.ReleaseCouponCommand;
import com.github.chenzm77.order.app.message.ReleaseInventoryMessage;
import com.github.chenzm77.order.app.message.RestoreCouponCommand;
import com.github.chenzm77.order.app.message.UseCouponCommand;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Slf4j
@Service
public class OrderApplicationService {

    @Resource
    private OrderDomainService orderDomainService;

    @Resource
    private DomainEventPublisher domainEventPublisher;

    @Resource
    private OrderCreateSagaApplicationService orderCreateSagaApplicationService;

    @Transactional
    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request, Long userId) {
        // v2.1：订单创建走 Saga（requestId 幂等 + 资源预留/绑定 + 逆序补偿）
        return orderCreateSagaApplicationService.createOrder(request, userId);
    }

    public OrderDTO queryOrder(Long orderId) {
        Order order = orderDomainService.getOrder(orderId);
        return toOrderDTO(order);
    }

    @Transactional
    public void cancelOrder(Long orderId, Long userId) {
        Order order = orderDomainService.cancelOrder(orderId, userId);

        // v2.1：释放库存（inventory.command.topic:ReleaseInventory）
        domainEventPublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.RELEASE_INVENTORY,
                ReleaseInventoryMessage.builder()
                        .orderId(order.getId())
                        .skuId(order.getSkuId())
                        .activityId(order.getActivityId())
                        .quantity(order.getQuantity())
                        .reason("USER_CANCEL")
                        .build());

        // v2.1：拼团订单取消团成员（groupbuy.command.topic:CancelGroupMember）
        if (order.isGroupBuy() && order.getTeamMemberId() != null) {
            domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.CANCEL_GROUP_MEMBER,
                    CancelGroupMemberMessage.builder()
                            .teamMemberId(order.getTeamMemberId())
                            .orderId(order.getId())
                            .teamId(order.getTeamId())
                            .reason("USER_CANCEL")
                            .build());
        }
        publishReleaseCoupon(order, "USER_CANCEL");
    }

    @Transactional
    public void handlePaymentSuccess(Long orderId, Long paidAt) {
        Order order = orderDomainService.handlePaymentSuccess(orderId);

        if (order.isGroupBuy()) {
            // 拼团：通知拼团服务成员已支付（groupbuy.command.topic:MarkGroupMemberPaid）
            domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.MARK_GROUP_MEMBER_PAID,
                    MarkGroupMemberPaidMessage.builder()
                            .teamMemberId(order.getTeamMemberId())
                            .orderId(order.getId())
                            .teamId(order.getTeamId())
                            .paidAt(paidAt)
                            .build());
        } else {
            // 普通订单：确认库存 + 创建履约单
            domainEventPublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.CONFIRM_INVENTORY,
                    ConfirmInventoryMessage.builder()
                            .orderId(order.getId())
                            .skuId(order.getSkuId())
                            .activityId(order.getActivityId())
                            .quantity(order.getQuantity())
                            .build());
            domainEventPublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.CREATE_FULFILLMENT,
                    CreateFulfillmentMessage.builder().orderId(order.getId()).build());
            // v2.1：进入 WAIT_SHIP 发布销售事实
            enterWaitShip(order.getId());
        }
        publishUseCoupon(order);
    }

    /**
     * v2.1：零元订单本地完成分支（幂等）。
     * payableAmount=0 不创建支付单；OrderCreateSaga COMPLETED 后调用。
     * 复用支付成功后的状态推进与副作用编排，与真实 PaymentSucceeded 竞争同一 CAS，只完成一次。
     */
    @Transactional
    public void completeZeroPayOrder(Long orderId) {
        Order order = orderDomainService.getOrder(orderId);
        if (!Constants.OrderStatus.CREATED.equals(order.getStatus())) {
            return; // 已由并发/真实支付完成，幂等 no-op
        }
        try {
            handlePaymentSuccess(orderId, System.currentTimeMillis());
        } catch (AppException e) {
            // CAS 竞争失败说明其他入口已推进订单，幂等成功
            log.warn("completeZeroPayOrder skipped (already progressed), orderId={}", orderId);
        }
    }

    @Transactional
    public void handleGroupSuccessForOrder(Long orderId) {
        orderDomainService.handleGroupSuccessForOrder(orderId);
        Order order = orderDomainService.getOrder(orderId);

        // 确认库存
        domainEventPublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.CONFIRM_INVENTORY,
                ConfirmInventoryMessage.builder()
                        .orderId(order.getId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).quantity(order.getQuantity()).build());
        // 创建履约单
        domainEventPublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.CREATE_FULFILLMENT,
                CreateFulfillmentMessage.builder().orderId(order.getId()).build());
        // v2.1：进入 WAIT_SHIP 发布销售事实
        enterWaitShip(order.getId());
    }

    /** 未支付订单超时取消（延时关单 / TeamClosed.cancelOrderIds）：仅 CREATED 可取消，其他状态 no-op */
    @Transactional
    public void handleTimeoutCancel(Long orderId) {
        Order order = orderDomainService.getOrder(orderId);
        String newStatus = orderDomainService.handleTeamTimeout(orderId);
        if (!Constants.OrderStatus.CANCELLED.equals(newStatus)) {
            return;
        }
        // 释放库存
        domainEventPublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.RELEASE_INVENTORY,
                ReleaseInventoryMessage.builder()
                        .orderId(order.getId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).quantity(order.getQuantity())
                        .reason("TIMEOUT_CANCEL").build());
        // 拼团订单取消团成员
        if (order.isGroupBuy() && order.getTeamMemberId() != null) {
            domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.CANCEL_GROUP_MEMBER,
                    CancelGroupMemberMessage.builder()
                            .teamMemberId(order.getTeamMemberId())
                            .orderId(order.getId())
                            .teamId(order.getTeamId())
                            .reason("TIMEOUT_CANCEL")
                            .build());
        }
        publishReleaseCoupon(order, "TIMEOUT_CANCEL");
    }

    /** 拼团失败已支付订单：进入 REFUNDING 并创建系统退款（refund.command.topic:CreateSystemRefund） */
    @Transactional
    public void handleTeamFailedRefund(Long orderId) {
        Order order = orderDomainService.getOrder(orderId);
        String newStatus = orderDomainService.handleTeamTimeout(orderId);
        if (!Constants.OrderStatus.REFUNDING.equals(newStatus)) {
            return;
        }
        domainEventPublisher.publish(Constants.MqTopic.REFUND_COMMAND, Constants.MqTag.CREATE_SYSTEM_REFUND,
                CreateSystemRefundCommand.builder()
                        .requestId("SYS_REFUND:" + order.getId())
                        .orderId(order.getId())
                        .userId(order.getUserId())
                        .refundAmount(order.getPayableAmount() != null ? order.getPayableAmount() : order.getAmount())
                        .reason("TEAM_TIMEOUT_REFUND")
                        .sourceBizId(String.valueOf(order.getId()))
                        .build());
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
        // v2.1：通知履约确认收货（fulfillment.command.topic:ReceiveFulfillment）
        domainEventPublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.RECEIVE_FULFILLMENT,
                ReceiveFulfillmentMessage.builder()
                        .orderId(orderId)
                        .receivedAt(System.currentTimeMillis())
                        .build());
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

    /** 退款成功后由订单服务统一中转库存和拼团 */
    @Transactional
    public void handleRefundSucceeded(Long orderId, String refundId) {
        orderDomainService.markRefunded(orderId);
        Order order = orderDomainService.getOrder(orderId);
        // v2.1：退款事实（order.event.topic:OrderRefunded）
        domainEventPublisher.publish(Constants.MqTopic.ORDER_EVENT, Constants.MqTag.ORDER_REFUNDED,
                OrderRefundedMessage.builder()
                        .refundId(refundId).orderId(order.getId()).spuId(order.getSpuId())
                        .skuId(order.getSkuId()).activityId(order.getActivityId())
                        .orderType(order.getOrderType()).quantity(order.getQuantity())
                        .build());
        // 通知库存服务退款（inventory.command.topic:RefundInventory）
        domainEventPublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.REFUND_INVENTORY,
                RefundInventoryMessage.builder()
                        .refundId(refundId).orderId(order.getId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).quantity(order.getQuantity()).build());
        // 拼团订单通知拼团服务（groupbuy.command.topic:RefundGroupMember）
        if (order.isGroupBuy() && order.getTeamMemberId() != null) {
            domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.REFUND_GROUP_MEMBER,
                    RefundGroupMemberMessage.builder()
                            .refundId(refundId)
                            .teamMemberId(order.getTeamMemberId())
                            .orderId(order.getId())
                            .teamId(order.getTeamId())
                            .reason("ORDER_REFUNDED")
                            .build());
        }
        // v2.1：退款成功通知履约标记退款（fulfillment.command.topic:RefundFulfillment）
        domainEventPublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.REFUND_FULFILLMENT,
                RefundFulfillmentMessage.builder()
                        .refundId(refundId).orderId(order.getId()).reason("ORDER_REFUNDED")
                        .build());
        publishRestoreCoupon(order, refundId);
    }

    /** v2.1：支付成功有券 → 核销（marketing.command.topic:UseCoupon） */
    private void publishUseCoupon(Order order) {
        if (order.getUserCouponId() == null) {
            return;
        }
        domainEventPublisher.publish(Constants.MqTopic.MARKETING_COMMAND, Constants.MqTag.USE_COUPON,
                UseCouponCommand.builder()
                        .orderId(order.getId()).userCouponId(order.getUserCouponId())
                        .usedAt(System.currentTimeMillis())
                        .build());
    }

    /** v2.1：取消/超时释放券（marketing.command.topic:ReleaseCoupon） */
    private void publishReleaseCoupon(Order order, String reason) {
        if (order.getUserCouponId() == null) {
            return;
        }
        domainEventPublisher.publish(Constants.MqTopic.MARKETING_COMMAND, Constants.MqTag.RELEASE_COUPON,
                ReleaseCouponCommand.builder()
                        .orderId(order.getId()).userCouponId(order.getUserCouponId()).reason(reason)
                        .build());
    }

    /** v2.1：退款成功恢复券（marketing.command.topic:RestoreCoupon，refundId 幂等） */
    private void publishRestoreCoupon(Order order, String refundId) {
        if (order.getUserCouponId() == null) {
            return;
        }
        domainEventPublisher.publish(Constants.MqTopic.MARKETING_COMMAND, Constants.MqTag.RESTORE_COUPON,
                RestoreCouponCommand.builder()
                        .refundId(refundId).orderId(order.getId())
                        .userCouponId(order.getUserCouponId()).reason("ORDER_REFUNDED")
                        .build());
    }

    /** v2.1：订单首次进入 WAIT_SHIP 的唯一入口，发布 OrderReadyToShip（状态幂等守卫） */
    private void enterWaitShip(Long orderId) {
        Order order = orderDomainService.getOrder(orderId);
        if (!Constants.OrderStatus.WAIT_SHIP.equals(order.getStatus())) {
            return;
        }
        domainEventPublisher.publish(Constants.MqTopic.ORDER_EVENT, Constants.MqTag.ORDER_READY_TO_SHIP,
                OrderReadyToShipMessage.builder()
                        .orderId(order.getId()).spuId(order.getSpuId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).orderType(order.getOrderType())
                        .quantity(order.getQuantity())
                        .build());
    }

    private OrderDTO toOrderDTO(Order o) {
        return OrderDTO.builder()
                .orderId(o.getId()).requestId(o.getRequestId()).userId(o.getUserId())
                .orderType(o.getOrderType()).spuId(o.getSpuId()).skuId(o.getSkuId())
                .activityId(o.getActivityId()).teamId(o.getTeamId()).teamMemberId(o.getTeamMemberId())
                .quantity(o.getQuantity()).amount(o.getAmount())
                .payableAmount(o.getPayableAmount()).originalAmount(o.getOriginalAmount())
                .activityDiscountAmount(o.getActivityDiscountAmount()).couponDiscountAmount(o.getCouponDiscountAmount())
                .addressId(o.getAddressId())
                .status(o.getStatus()).createTime(o.getCreateTime()).updateTime(o.getUpdateTime())
                .build();
    }
}
