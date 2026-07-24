package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.domain.event.OrderCancelledEvent;
import com.github.chenzm77.order.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * Order 服务内部 MQ 消费者。
 * 延时关单、外部服务事件（支付/成团/履约/退单）推进订单状态。
 */
@Component
public class OrderEventConsumer {

    @Resource
    private OrderApplicationService orderApplicationService;

    /** 15 分钟延时关单 */
    @Component
    @RocketMQMessageListener(topic = Constants.MqTopic.ORDER_DELAY_CANCEL,
            consumerGroup = "order-delay-cancel-consumer")
    public class OrderDelayCancelListener implements RocketMQListener<OrderCancelledEvent> {
        @Override
        public void onMessage(OrderCancelledEvent event) {
            orderApplicationService.handleTimeoutCancel(event.getOrderId());
        }
    }

    /** 支付成功（来自支付服务） */
    @Component
    @RocketMQMessageListener(topic = "payment.event.topic",
            consumerGroup = "order-payment-success-consumer")
    public class PaymentSuccessListener implements RocketMQListener<OrderCancelledEvent> {
        @Override
        public void onMessage(OrderCancelledEvent event) {
            orderApplicationService.handlePaymentSuccess(event.getOrderId());
        }
    }

    /** 成团成功（来自拼团服务） */
    @Component
    @RocketMQMessageListener(topic = "groupbuy.event.topic",
            consumerGroup = "order-group-success-consumer")
    public class GroupTeamSuccessListener implements RocketMQListener<OrderCancelledEvent> {
        @Override
        public void onMessage(OrderCancelledEvent event) {
            orderApplicationService.handleGroupSuccessForOrder(event.getOrderId());
        }
    }

    /** 团超时（来自拼团服务） */
    @Component
    @RocketMQMessageListener(topic = "groupbuy.event.topic",
            consumerGroup = "order-team-timeout-consumer")
    public class TeamTimeoutListener implements RocketMQListener<OrderCancelledEvent> {
        @Override
        public void onMessage(OrderCancelledEvent event) {
            orderApplicationService.handleTimeoutCancel(event.getOrderId());
        }
    }

    /** 履约发货（来自履约服务） */
    @Component
    @RocketMQMessageListener(topic = "fulfillment.event.topic",
            consumerGroup = "order-fulfillment-shipped-consumer")
    public class FulfillmentShippedListener implements RocketMQListener<OrderCancelledEvent> {
        @Override
        public void onMessage(OrderCancelledEvent event) {
            orderApplicationService.markShipped(event.getOrderId());
        }
    }

    /** 履约收货（来自履约服务） */
    @Component
    @RocketMQMessageListener(topic = "fulfillment.event.topic",
            consumerGroup = "order-fulfillment-received-consumer")
    public class FulfillmentReceivedListener implements RocketMQListener<OrderCancelledEvent> {
        @Override
        public void onMessage(OrderCancelledEvent event) {
            orderApplicationService.markReceived(event.getOrderId());
        }
    }

    /** 退单-退款中（来自退单服务） */
    @Component
    @RocketMQMessageListener(topic = "refund.event.topic",
            consumerGroup = "order-refunding-consumer")
    public class MarkRefundingListener implements RocketMQListener<OrderCancelledEvent> {
        @Override
        public void onMessage(OrderCancelledEvent event) {
            orderApplicationService.markRefunding(event.getOrderId());
        }
    }

    /** 退单-已退款（来自退单服务） */
    @Component
    @RocketMQMessageListener(topic = "refund.event.topic",
            consumerGroup = "order-refunded-consumer")
    public class MarkRefundedListener implements RocketMQListener<OrderCancelledEvent> {
        @Override
        public void onMessage(OrderCancelledEvent event) {
            orderApplicationService.markRefunded(event.getOrderId());
        }
    }
}
