package com.github.chenzm77.order.trigger.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.infrastructure.adapter.consume.MqConsumeGuard;
import com.github.chenzm77.order.infrastructure.adapter.consume.MqConsumeStatus;
import com.github.chenzm77.order.trigger.mq.message.PaymentSucceededMessage;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1：payment.event.topic:PaymentSucceeded。
 * 消费幂等：mq_consume_log（consumer_group, msgId）SUCCESS 跳过；业务 CAS 幂等兜底。
 */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.PAYMENT_EVENT,
        selectorExpression = Constants.MqTag.PAYMENT_SUCCEEDED,
        consumerGroup = "order-payment-succeeded-v1")
public class PaymentSuccessConsumer implements RocketMQListener<MessageExt> {

    public static final String CONSUMER_GROUP = "order-payment-succeeded-v1";
    public static final String MESSAGE_TYPE = "PaymentSucceeded";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Resource
    private OrderApplicationService orderApplicationService;

    @Resource
    private MqConsumeGuard consumeGuard;

    @Override
    public void onMessage(MessageExt msg) {
        String msgId = msg.getMsgId();
        if (!consumeGuard.tryConsume(CONSUMER_GROUP, msgId, MESSAGE_TYPE)) {
            return; // 幂等：已 SUCCESS
        }
        try {
            PaymentSucceededMessage m = MAPPER.readValue(msg.getBody(), PaymentSucceededMessage.class);
            orderApplicationService.handlePaymentSuccess(m.getOrderId(), m.getPaidAt());
            consumeGuard.markSuccess(CONSUMER_GROUP, msgId);
        } catch (AppException e) {
            // 业务规则/状态非法为永久错误：DEAD 并告警，禁止无限重试
            consumeGuard.markFailed(CONSUMER_GROUP, msgId, MqConsumeStatus.DEAD, e.getMessage());
            log.warn("PaymentSucceeded dead orderId-agnostic msgId={} msg={}", msgId, e.getMessage());
        } catch (Exception e) {
            // 可重试异常：记录后抛出，交给 RocketMQ 重试
            consumeGuard.markFailed(CONSUMER_GROUP, msgId, MqConsumeStatus.RETRYABLE_FAILED, e.getMessage());
            throw new RuntimeException(e);
        }
    }
}
