package com.github.chenzm77.marketing.trigger.mq;

import com.github.chenzm77.marketing.app.integration.inbound.command.RestoreCouponCommandMessage;
import com.github.chenzm77.marketing.app.service.OrderCouponApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/** 退款恢复：marketing.command.topic:RestoreCoupon → 有效期内归还，过期则标记 EXPIRED */
@Component
@RocketMQMessageListener(topic = "marketing.command.topic",
        selectorExpression = "RestoreCoupon",
        consumerGroup = "marketing-restore-coupon-v1")
public class RestoreCouponCommandConsumer implements RocketMQListener<RestoreCouponCommandMessage> {

    @Resource
    private OrderCouponApplicationService orderCouponApplicationService;

    @Override
    public void onMessage(RestoreCouponCommandMessage message) {
        orderCouponApplicationService.restoreOrderCoupon(message.getRefundId(), message.getOrderId());
    }
}
