package com.github.chenzm77.goods.infrastructure.adapter.mq;

import com.github.chenzm77.goods.domain.event.publisher.DomainEventPublisher;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import com.github.chenzm77.goods.types.exception.AppException;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class RocketMqDomainEventPublisher implements DomainEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Override
    public void publish(String topic, Object event) {
        try {
            rocketMQTemplate.convertAndSend(topic, event);
        } catch (Exception e) {
            throw new AppException(ResponseCode.MQ_EVENT_PUBLISH_ERROR.getCode(), ResponseCode.MQ_EVENT_PUBLISH_ERROR.getInfo());
        }
    }

    @Override
    public void publish(String topic, String tag, Object event) {
        try {
            rocketMQTemplate.convertAndSend(topic + ":" + tag, event);
        } catch (Exception e) {
            throw new AppException(ResponseCode.MQ_EVENT_PUBLISH_ERROR.getCode(), ResponseCode.MQ_EVENT_PUBLISH_ERROR.getInfo());
        }
    }
}
