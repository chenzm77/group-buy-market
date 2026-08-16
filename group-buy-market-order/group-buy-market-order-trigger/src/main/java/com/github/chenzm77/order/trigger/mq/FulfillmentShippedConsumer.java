package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.trigger.mq.message.FulfillmentShippedMessage;
import com.github.chenzm77.order.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1：fulfillment.event.topic:FulfillmentShipped → 单调推进到 SHIPPED。
 * 幂等/乱序由订单状态与 CAS 决定；异常向外抛出交给 RocketMQ 重试。
 */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_EVENT,
        selectorExpression = Constants.MqTag.FULFILLMENT_SHIPPED,
        consumerGroup = "order-fulfillment-shipped-v1")
public class FulfillmentShippedConsumer implements RocketMQListener<FulfillmentShippedMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(FulfillmentShippedMessage m) {
        if (m.getOrderId() == null) {
            throw new IllegalArgumentException("FulfillmentShipped 缺少必填 orderId");
        }
        orderApplicationService.markShipped(m.getOrderId());
    }
}
