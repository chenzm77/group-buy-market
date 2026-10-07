package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.app.integration.inbound.event.PaymentSucceededEventMessage;
import com.github.chenzm77.order.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/**
 * v2.1：payment.event.topic:PaymentSucceeded，幂等支付推进。
 * 消费幂等由订单状态/CAS 决定：重复消息 App 返回 no-op；业务/序列化异常向外抛出交给 RocketMQ 重试。
 * 不使用 mq_consume_log / broker msgId 建通用幂等。
 */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.PAYMENT_EVENT,
        selectorExpression = Constants.MqTag.PAYMENT_SUCCEEDED,
        consumerGroup = "order-payment-succeeded-v1")
public class PaymentSucceededEventConsumer implements RocketMQListener<PaymentSucceededEventMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(PaymentSucceededEventMessage m) {
        if (m.getOrderId() == null) {
            throw new IllegalArgumentException("PaymentSucceeded 缺少必填 orderId");
        }
        orderApplicationService.handlePaymentSuccess(m.getOrderId(), m.getPaidAt());
    }
}
