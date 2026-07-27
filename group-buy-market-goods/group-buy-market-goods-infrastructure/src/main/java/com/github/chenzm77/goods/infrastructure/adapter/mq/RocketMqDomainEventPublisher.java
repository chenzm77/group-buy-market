package com.github.chenzm77.goods.infrastructure.adapter.mq;

import com.github.chenzm77.goods.domain.event.DomainEvent;
import com.github.chenzm77.goods.domain.event.DomainEventPublisher;
import com.github.chenzm77.goods.domain.event.SpuIndexRebuildEvent;
import com.github.chenzm77.goods.types.common.Constants;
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
    public void publish(DomainEvent event) {
        try {
            rocketMQTemplate.convertAndSend(topicMapping(event), event);
        } catch (Exception e) {
            throw new AppException(ResponseCode.MQ_EVENT_PUBLISH_ERROR.getCode(), ResponseCode.MQ_EVENT_PUBLISH_ERROR.getInfo());
        }
    }

    private String topicMapping(DomainEvent event) {
        if (event instanceof SpuIndexRebuildEvent) {
            return Constants.MqTopic.SPU_INDEX_REBUILD;
        }
        throw new AppException(ResponseCode.MQ_EVENT_TOPIC_NOT_FOUND.getCode(), ResponseCode.MQ_EVENT_TOPIC_NOT_FOUND.getInfo());
    }
}
