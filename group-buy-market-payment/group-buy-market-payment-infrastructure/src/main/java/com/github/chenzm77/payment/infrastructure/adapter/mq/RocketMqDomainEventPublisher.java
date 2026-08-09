package com.github.chenzm77.payment.infrastructure.adapter.mq;

import com.github.chenzm77.payment.api.event.PaymentSucceededEvent;
import com.github.chenzm77.payment.domain.event.DomainEventPublisher;
import com.github.chenzm77.payment.types.common.Constants;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.payment.types.event.BaseEvent;
import com.github.chenzm77.payment.types.exception.AppException;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class RocketMqDomainEventPublisher implements DomainEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Override
    public void publish(BaseEvent event) {
        // v2.1：精确 Tag 发送（PaymentSucceeded），禁止无 Tag 裸发导致消费者 Tag 过滤不到
        if (event instanceof PaymentSucceededEvent) {
            rocketMQTemplate.convertAndSend(Constants.MqTopic.PAYMENT_EVENT + ":" + Constants.MqTag.PAYMENT_SUCCEEDED, event);
            return;
        }
        throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(), "未配置Topic/Tag映射: " + event.getClass().getName());
    }

    @Override
    public void publish(String topic, String tag, Object event) {
        rocketMQTemplate.convertAndSend(topic + ":" + tag, event);
    }
}
