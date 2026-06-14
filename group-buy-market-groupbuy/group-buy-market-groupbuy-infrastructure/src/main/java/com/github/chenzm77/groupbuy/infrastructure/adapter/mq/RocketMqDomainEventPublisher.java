package com.github.chenzm77.groupbuy.infrastructure.adapter.mq;

import com.github.chenzm77.groupbuy.domain.event.DomainEventPublisher;
import com.github.chenzm77.groupbuy.domain.event.GroupTeamSuccessEvent;
import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.event.BaseEvent;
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
        if (event instanceof GroupTeamSuccessEvent)
            return Constants.MqTopic.GROUP_TEAM_SUCCESS;
        throw new IllegalArgumentException("未配置Topic映射: " + event.getClass().getName());
    }
}
