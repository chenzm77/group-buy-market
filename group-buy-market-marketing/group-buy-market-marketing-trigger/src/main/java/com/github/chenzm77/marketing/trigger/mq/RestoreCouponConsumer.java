package com.github.chenzm77.marketing.trigger.mq;

import com.github.chenzm77.marketing.app.message.RestoreCouponCommand;
import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 退款恢复：marketing.command.topic:RestoreCoupon → USED→AVAILABLE/补发 */
@Component
@RocketMQMessageListener(topic = "marketing.command.topic",
        selectorExpression = "RestoreCoupon",
        consumerGroup = "marketing-restore-coupon-v1")
public class RestoreCouponConsumer implements RocketMQListener<RestoreCouponCommand> {

    @Resource
    private MarketingApplicationService marketingApplicationService;

    @Override
    public void onMessage(RestoreCouponCommand message) {
        marketingApplicationService.handleRestoreCoupon(message);
    }
}
