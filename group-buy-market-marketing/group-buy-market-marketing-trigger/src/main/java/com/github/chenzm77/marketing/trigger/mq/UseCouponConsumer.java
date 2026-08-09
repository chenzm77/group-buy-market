package com.github.chenzm77.marketing.trigger.mq;

import com.github.chenzm77.marketing.app.message.UseCouponCommand;
import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 支付核销：marketing.command.topic:UseCoupon → LOCKED→USED */
@Component
@RocketMQMessageListener(topic = "marketing.command.topic",
        selectorExpression = "UseCoupon",
        consumerGroup = "marketing-use-coupon-v1")
public class UseCouponConsumer implements RocketMQListener<UseCouponCommand> {

    @Resource
    private MarketingApplicationService marketingApplicationService;

    @Override
    public void onMessage(UseCouponCommand message) {
        marketingApplicationService.handleUseCoupon(message);
    }
}
