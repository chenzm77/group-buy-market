package com.github.chenzm77.payment.infrastructure.adapter.mq;

import com.github.chenzm77.payment.domain.event.DomainEventPublisher;
import com.github.chenzm77.payment.types.common.Constants;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.payment.types.event.BaseEvent;
import com.github.chenzm77.common.exception.AppException;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
public class RocketMqDomainEventPublisher implements DomainEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Override
    public void publish(BaseEvent event) {
        if ("PaymentSucceededEvent".equals(event.getClass().getSimpleName())) {
            rocketMQTemplate.convertAndSend(
                    Constants.MqTopic.PAYMENT_EVENT + ":" + Constants.MqTag.PAYMENT_SUCCEEDED, event);
            return;
        }
        throw new AppException(
                ResponseCode.SYSTEM_ERROR.getCode(),
                "未配置Topic/Tag映射: " + event.getClass().getName(),
                ResponseCode.SYSTEM_ERROR.getCategory());
    }

    @Override
    public void publish(String topic, String tag, Object event) {
        rocketMQTemplate.convertAndSend(topic + ":" + tag, event);
    }
}
