package com.github.chenzm77.order.trigger.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.infrastructure.adapter.consume.MqConsumeGuard;
import com.github.chenzm77.order.infrastructure.adapter.consume.MqConsumeStatus;
import com.github.chenzm77.order.trigger.mq.message.FulfillmentShippedMessage;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1：fulfillment.event.topic:FulfillmentShipped → WAIT_SHIP→SHIPPED。
 * 消费幂等：mq_consume_log（consumer_group, msgId）SUCCESS 跳过；业务 CAS 兜底。
 */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_EVENT,
        selectorExpression = Constants.MqTag.FULFILLMENT_SHIPPED,
        consumerGroup = "order-fulfillment-shipped-v1")
public class FulfillmentShippedConsumer implements RocketMQListener<MessageExt> {

    public static final String CONSUMER_GROUP = "order-fulfillment-shipped-v1";
    public static final String MESSAGE_TYPE = "FulfillmentShipped";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Resource
    private OrderApplicationService orderApplicationService;

    @Resource
    private MqConsumeGuard consumeGuard;

    @Override
    public void onMessage(MessageExt msg) {
        String msgId = msg.getMsgId();
        if (!consumeGuard.tryConsume(CONSUMER_GROUP, msgId, MESSAGE_TYPE)) {
            return;
        }
        try {
            FulfillmentShippedMessage m = MAPPER.readValue(msg.getBody(), FulfillmentShippedMessage.class);
            orderApplicationService.markShipped(m.getOrderId());
            consumeGuard.markSuccess(CONSUMER_GROUP, msgId);
        } catch (AppException e) {
            consumeGuard.markFailed(CONSUMER_GROUP, msgId, MqConsumeStatus.DEAD, e.getMessage());
            log.warn("FulfillmentShipped dead msgId={} msg={}", msgId, e.getMessage());
        } catch (Exception e) {
            consumeGuard.markFailed(CONSUMER_GROUP, msgId, MqConsumeStatus.RETRYABLE_FAILED, e.getMessage());
            throw new RuntimeException(e);
        }
    }
}
