package com.github.chenzm77.marketing.trigger.mq;

import com.github.chenzm77.marketing.app.integration.inbound.command.RestoreCouponCommandMessage;
import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/** 退款恢复：marketing.command.topic:RestoreCoupon → USED→AVAILABLE/补发 */
@Component
@RocketMQMessageListener(topic = "marketing.command.topic",
        selectorExpression = "RestoreCoupon",
        consumerGroup = "marketing-restore-coupon-v1")
public class RestoreCouponCommandConsumer implements RocketMQListener<RestoreCouponCommandMessage> {

    @Resource
    private MarketingApplicationService marketingApplicationService;

    @Override
    public void onMessage(RestoreCouponCommandMessage message) {
        marketingApplicationService.handleRestoreCoupon(message);
    }
}
