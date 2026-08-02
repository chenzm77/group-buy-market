package com.github.chenzm77.payment.infrastructure.adapter.mq;

import com.github.chenzm77.payment.api.event.PaymentSuccessEvent;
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
        rocketMQTemplate.convertAndSend(topicMapping(event), event);
    }

    private String topicMapping(BaseEvent event) {
        if (event instanceof PaymentSuccessEvent) {
            return Constants.MqTopic.PAYMENT_EVENT;
        }
        throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(), "未配置Topic映射: " + event.getClass().getName());
    }
}
