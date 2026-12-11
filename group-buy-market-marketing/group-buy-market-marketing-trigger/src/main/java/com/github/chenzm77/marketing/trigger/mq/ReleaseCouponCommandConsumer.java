package com.github.chenzm77.marketing.trigger.mq;


import com.github.chenzm77.marketing.app.integration.inbound.command.ReleaseCouponCommandMessage;
import com.github.chenzm77.marketing.app.service.OrderCouponApplicationService;

import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/** 取消释放：marketing.command.topic:ReleaseCoupon → LOCKED→AVAILABLE/EXPIRED */
@Component
@RocketMQMessageListener(topic = "marketing.command.topic",
        selectorExpression = "ReleaseCoupon",
        consumerGroup = "marketing-release-coupon-v1")
public class ReleaseCouponCommandConsumer implements RocketMQListener<ReleaseCouponCommandMessage> {

    @Resource
    private OrderCouponApplicationService orderCouponApplicationService;

    @Override
    public void onMessage(ReleaseCouponCommandMessage message) {
        orderCouponApplicationService.releaseOrderCoupon(message.getOrderId(), message.getReason());
    }
}
