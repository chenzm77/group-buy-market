package com.github.chenzm77.groupbuy.infrastructure.adapter.mq;

import com.github.chenzm77.groupbuy.domain.event.*;
import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import com.github.chenzm77.groupbuy.types.exception.AppException;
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
        // v2.0：团相关领域事件统一走 groupbuy.event.topic
        if (event instanceof TeamCreatedEvent
                || event instanceof TeamJoinedEvent
                || event instanceof TeamSucceededEvent
                || event instanceof TeamClosedEvent) {
            return Constants.MqTopic.GROUPBUY_EVENT;
        }
        if (event instanceof GroupTeamSuccessEvent)
            return Constants.MqTopic.GROUP_TEAM_SUCCESS;
        throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(), "未配置Topic映射: " + event.getClass().getName());
    }
}
