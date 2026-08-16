package com.github.chenzm77.order.app.service;

import com.github.chenzm77.order.api.dto.*;
import com.github.chenzm77.order.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.order.app.process.OrderCreationProcess;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.service.OrderDomainService;
import com.github.chenzm77.order.domain.order.model.valueobject.OrderStateTransition;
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
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
public class OrderApplicationService {

    @Resource
    private OrderCreationProcess orderCreationProcess;

    @Resource
    private OrderDomainService orderDomainService;

    @Resource
    private IntegrationMessagePublisher messagePublisher;

    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request, Long userId) {
        return orderCreationProcess.createOrder(request, userId);
    }

    public OrderDTO queryOrder(Long orderId) {
        Order order = orderDomainService.getOrder(orderId);
        return toOrderDTO(order);
    }

    @Transactional
    public void cancelOrder(Long orderId, Long userId) {
        OrderStateTransition r = orderDomainService.cancelOrder(orderId, userId);
        if (!r.isChanged()) {
            return; // 已取消：幂等 no-op，不重复释放资源
        }
        Order order = r.getOrder();
        publishReleaseInventory(order, "USER_CANCEL");
        publishCancelGroupMember(order, "USER_CANCEL");
        publishReleaseCoupon(order, "USER_CANCEL");
    }

    @Transactional
    public void handlePaymentSuccess(Long orderId, Long paidAt) {
        OrderStateTransition r = orderDomainService.handlePaymentSuccess(orderId);
        if (!r.isChanged()) {
            return; // 已推进/重复支付：幂等 no-op，不重复写下游 Outbox
        }
        Order order = r.getOrder();
        if (order.isGroupBuy()) {
            publishMarkGroupMemberPaid(order, paidAt);
        } else {
            publishConfirmInventory(order);
            publishCreateFulfillment(order);
            // v2.1：进入 WAIT_SHIP 发布销售事实
            enterWaitShip(order.getId());
        }
        publishUseCoupon(order);
    }

    @Transactional
    public void handleGroupSuccessForOrder(Long orderId) {
        OrderStateTransition r = orderDomainService.handleGroupSuccessForOrder(orderId);
        if (!r.isChanged()) {
            return; // 已成团/更后：幂等 no-op
        }
        Order order = r.getOrder();
        publishConfirmInventory(order);
        publishCreateFulfillment(order);
        // v2.1：进入 WAIT_SHIP 发布销售事实
        enterWaitShip(order.getId());
    }

    /** 未支付订单超时取消（延时关单 / TeamClosed.cancelOrderIds）：仅 CREATED 可取消，其他状态 no-op */
    @Transactional
    public void handleTimeoutCancel(Long orderId) {
        OrderStateTransition r = orderDomainService.handleTeamTimeout(orderId);
        if (!r.isChanged()) {
            return;
        }
        Order order = r.getOrder();
        if (!Constants.OrderStatus.CANCELLED.equals(order.getStatus())) {
            return; // 走到 REFUNDING（上游误判）不在此处理退款
        }
        publishReleaseInventory(order, "TIMEOUT_CANCEL");
        publishCancelGroupMember(order, "TIMEOUT_CANCEL");
        publishReleaseCoupon(order, "TIMEOUT_CANCEL");
    }

    /** 未支付超时延时消息入口：校验 deadlineAt/expectedStatus，未到截止或状态不匹配则 no-op/重试 */
    @Transactional
    public void handleCancelUnpaidOrder(Long orderId, String expectedStatus, Long deadlineAtMs) {
        if (deadlineAtMs != null && System.currentTimeMillis() < deadlineAtMs) {
            // 消息提前到达：抛异常交给 RocketMQ 重试，不能提前关单
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "未到截止时间，延时消息提前到达 orderId=" + orderId);
        }
        Order order = orderDomainService.getOrder(orderId);
        if (expectedStatus != null && !expectedStatus.equals(order.getStatus())) {
            // 订单已支付/已取消等：不再取消，no-op
            return;
        }
        handleTimeoutCancel(orderId);
    }

    /** 拼团失败已支付订单：进入 REFUNDING 并创建系统退款（refund.command.topic:CreateSystemRefund） */
    @Transactional
    public void handleTeamFailedRefund(Long orderId) {
        OrderStateTransition r = orderDomainService.handleTeamTimeout(orderId);
        if (!r.isChanged()) {
            return;
        }
        Order order = r.getOrder();
        if (!Constants.OrderStatus.REFUNDING.equals(order.getStatus())) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.REFUND_COMMAND, Constants.MqTag.CREATE_SYSTEM_REFUND,
                CreateSystemRefundCommand.builder()
                        .requestId("SYS_REFUND:" + order.getId())
                        .orderId(order.getId())
                        .userId(order.getUserId())
                        .refundAmount(order.getPayableAmount() != null ? order.getPayableAmount() : order.getAmount())
                        .reason("TEAM_TIMEOUT_REFUND")
                        .sourceBizId(String.valueOf(order.getId()))
                        .build(),
                String.valueOf(order.getId()),
                "CreateSystemRefund:SYS_REFUND:" + order.getId(),
                null);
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
        OrderStateTransition r = orderDomainService.markReceived(orderId);
        if (!r.isChanged()) {
            return; // 已收货：幂等 no-op，不重复发 ReceiveFulfillment
        }
        // v2.1：通知履约确认收货（fulfillment.command.topic:ReceiveFulfillment）
        messagePublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.RECEIVE_FULFILLMENT,
                ReceiveFulfillmentMessage.builder()
                        .orderId(orderId)
                        .receivedAt(System.currentTimeMillis())
                        .build(),
                String.valueOf(orderId),
                "ReceiveFulfillment:" + orderId,
                null);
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

    /** 退款成功后由订单服务统一中转库存、拼团、履约、券 */
    @Transactional
    public void handleRefundSucceeded(Long orderId, String refundId) {
        OrderStateTransition r = orderDomainService.markRefunded(orderId);
        if (!r.isChanged()) {
            return; // 已退款：幂等 no-op，不重复写五类退款 Outbox
        }
        Order order = r.getOrder();
        messagePublisher.publish(Constants.MqTopic.ORDER_EVENT, Constants.MqTag.ORDER_REFUNDED,
                OrderRefundedMessage.builder()
                        .refundId(refundId).orderId(order.getId()).spuId(order.getSpuId())
                        .skuId(order.getSkuId()).activityId(order.getActivityId())
                        .orderType(order.getOrderType()).quantity(order.getQuantity())
                        .build(),
                String.valueOf(order.getId()),
                "OrderRefunded:" + refundId + ":" + order.getId(),
                null);
        messagePublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.REFUND_INVENTORY,
                RefundInventoryMessage.builder()
                        .refundId(refundId).orderId(order.getId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).quantity(order.getQuantity()).build(),
                String.valueOf(order.getId()),
                "RefundInventory:" + refundId + ":" + order.getId(),
                null);
        if (order.isGroupBuy() && order.getTeamMemberId() != null) {
            messagePublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.REFUND_GROUP_MEMBER,
                    RefundGroupMemberMessage.builder()
                            .refundId(refundId)
                            .teamMemberId(order.getTeamMemberId())
                            .orderId(order.getId())
                            .teamId(order.getTeamId())
                            .reason("ORDER_REFUNDED")
                            .build(),
                    String.valueOf(order.getTeamMemberId()),
                    "RefundGroupMember:" + refundId + ":" + order.getId(),
                    null);
        }
        messagePublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.REFUND_FULFILLMENT,
                RefundFulfillmentMessage.builder()
                        .refundId(refundId).orderId(order.getId()).reason("ORDER_REFUNDED")
                        .build(),
                String.valueOf(order.getId()),
                "RefundFulfillment:" + refundId + ":" + order.getId(),
                null);
        publishRestoreCoupon(order, refundId);
    }

    // ===== 私有的 Outbox 发布封装（全部补齐 businessKey/dedupKey，禁止全 null） =====

    private void publishConfirmInventory(Order order) {
        messagePublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.CONFIRM_INVENTORY,
                ConfirmInventoryMessage.builder()
                        .orderId(order.getId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).quantity(order.getQuantity()).build(),
                String.valueOf(order.getId()),
                "ConfirmInventory:" + order.getId(),
                null);
    }

    private void publishReleaseInventory(Order order, String reason) {
        messagePublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.RELEASE_INVENTORY,
                ReleaseInventoryMessage.builder()
                        .orderId(order.getId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).quantity(order.getQuantity())
                        .reason(reason).build(),
                String.valueOf(order.getId()),
                "ReleaseInventory:" + order.getId(),
                null);
    }

    private void publishCreateFulfillment(Order order) {
        messagePublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.CREATE_FULFILLMENT,
                CreateFulfillmentMessage.builder().orderId(order.getId()).build(),
                String.valueOf(order.getId()),
                "CreateFulfillment:" + order.getId(),
                null);
    }

    private void publishMarkGroupMemberPaid(Order order, Long paidAt) {
        messagePublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.MARK_GROUP_MEMBER_PAID,
                MarkGroupMemberPaidMessage.builder()
                        .teamMemberId(order.getTeamMemberId())
                        .orderId(order.getId())
                        .teamId(order.getTeamId())
                        .paidAt(paidAt)
                        .build(),
                String.valueOf(order.getTeamMemberId()),
                "MarkGroupMemberPaid:" + order.getId(),
                null);
    }

    private void publishCancelGroupMember(Order order, String reason) {
        if (!order.isGroupBuy() || order.getTeamMemberId() == null) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.CANCEL_GROUP_MEMBER,
                CancelGroupMemberMessage.builder()
                        .teamMemberId(order.getTeamMemberId())
                        .orderId(order.getId())
                        .teamId(order.getTeamId())
                        .reason(reason)
                        .build(),
                String.valueOf(order.getTeamMemberId()),
                "CancelGroupMember:" + order.getId(),
                null);
    }

    /** v2.1：支付成功有券 → 核销（marketing.command.topic:UseCoupon） */
    private void publishUseCoupon(Order order) {
        if (order.getUserCouponId() == null) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.MARKETING_COMMAND, Constants.MqTag.USE_COUPON,
                UseCouponCommand.builder()
                        .orderId(order.getId()).userCouponId(order.getUserCouponId())
                        .usedAt(System.currentTimeMillis())
                        .build(),
                String.valueOf(order.getUserCouponId()),
                "UseCoupon:" + order.getId() + ":" + order.getUserCouponId(),
                null);
    }

    /** v2.1：取消/超时释放券（marketing.command.topic:ReleaseCoupon） */
    private void publishReleaseCoupon(Order order, String reason) {
        if (order.getUserCouponId() == null) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.MARKETING_COMMAND,
                Constants.MqTag.RELEASE_COUPON,
                ReleaseCouponCommand.builder()
                        .orderId(order.getId())
                        .userCouponId(order.getUserCouponId())
                        .reason(reason)
                        .build(),
                String.valueOf(order.getUserCouponId()),
                "ReleaseCoupon:" + order.getId() + ":" + order.getUserCouponId(),
                null);
    }

    /** v2.1：退款成功恢复券（marketing.command.topic:RestoreCoupon，refundId 幂等） */
    private void publishRestoreCoupon(Order order, String refundId) {
        if (order.getUserCouponId() == null) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.MARKETING_COMMAND, Constants.MqTag.RESTORE_COUPON,
                RestoreCouponCommand.builder()
                        .refundId(refundId).orderId(order.getId())
                        .userCouponId(order.getUserCouponId()).reason("ORDER_REFUNDED")
                        .build(),
                String.valueOf(order.getUserCouponId()),
                "RestoreCoupon:" + refundId + ":" + order.getUserCouponId(),
                null);
    }

    /** v2.1：订单首次进入 WAIT_SHIP 的唯一入口，发布 OrderReadyToShip（仅 changed 时调用） */
    private void enterWaitShip(Long orderId) {
        Order order = orderDomainService.getOrder(orderId);
        if (!Constants.OrderStatus.WAIT_SHIP.equals(order.getStatus())) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.ORDER_EVENT, Constants.MqTag.ORDER_READY_TO_SHIP,
                OrderReadyToShipMessage.builder()
                        .orderId(order.getId()).spuId(order.getSpuId()).skuId(order.getSkuId())
                        .activityId(order.getActivityId()).orderType(order.getOrderType())
                        .quantity(order.getQuantity())
                        .build(),
                String.valueOf(order.getId()),
                "OrderReadyToShip:" + order.getId(),
                null);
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
