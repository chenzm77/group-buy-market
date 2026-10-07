package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.app.integration.inbound.event.FulfillmentArrivedEventMessage;
import com.github.chenzm77.order.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/**
 * v2.1：fulfillment.event.topic:FulfillmentArrived → 单调推进到 ARRIVED（抗乱序）。
 * 到货可先于发货到达：WAIT_SHIP|SHIPPED 均可推进，后到 Shipped 不倒退。
 */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_EVENT,
        selectorExpression = Constants.MqTag.FULFILLMENT_ARRIVED,
        consumerGroup = "order-fulfillment-arrived-v1")
public class FulfillmentArrivedEventConsumer implements RocketMQListener<FulfillmentArrivedEventMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(FulfillmentArrivedEventMessage m) {
        if (m.getOrderId() == null) {
            throw new IllegalArgumentException("FulfillmentArrived 缺少必填 orderId");
        }
        orderApplicationService.markArrived(m.getOrderId());
    }
}
