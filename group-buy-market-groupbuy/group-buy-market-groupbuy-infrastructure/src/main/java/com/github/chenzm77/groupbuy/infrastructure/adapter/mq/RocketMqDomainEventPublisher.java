package com.github.chenzm77.groupbuy.infrastructure.adapter.mq;

import com.github.chenzm77.groupbuy.domain.event.*;
import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import com.github.chenzm77.groupbuy.types.exception.AppException;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class RocketMqDomainEventPublisher implements DomainEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Override
    public void publish(BaseEvent event) {
        // v2.1：精确 Tag 发送（messageType 与 Tag 一致，禁止无 Tag 裸发）
        String[] topicTag = topicTagMapping(event);
        rocketMQTemplate.convertAndSend(topicTag[0] + ":" + topicTag[1], event);
    }

    @Override
    public void publishCommand(String topic, String tag, Object payload) {
        rocketMQTemplate.convertAndSend(topic + ":" + tag, payload);
    }

    @Override
    public void sendDelayCommand(String topic, String tag, Object payload, int delaySeconds) {
        rocketMQTemplate.syncSend(topic + ":" + tag,
                MessageBuilder.withPayload(payload).build(), 3000, toDelayLevel(delaySeconds));
    }

    /** 领域事件 → [Topic, Tag] 映射：全部走 groupbuy.event.topic + 精确 Tag（messageType 与 Tag 一致） */
    private String[] topicTagMapping(BaseEvent event) {
        if (event instanceof TeamCreatedEvent)
            return new String[]{Constants.MqTopic.GROUPBUY_EVENT, Constants.MqTag.TEAM_OPENED};
        if (event instanceof TeamJoinedEvent)
            return new String[]{Constants.MqTopic.GROUPBUY_EVENT, Constants.MqTag.TEAM_JOINED};
        if (event instanceof TeamMemberReleasedEvent)
            return new String[]{Constants.MqTopic.GROUPBUY_EVENT, Constants.MqTag.TEAM_MEMBER_RELEASED};
        if (event instanceof TeamSucceededEvent)
            return new String[]{Constants.MqTopic.GROUPBUY_EVENT, Constants.MqTag.TEAM_SUCCEEDED};
        if (event instanceof TeamClosedEvent)
            return new String[]{Constants.MqTopic.GROUPBUY_EVENT, Constants.MqTag.TEAM_CLOSED};
        throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(), "未配置Topic/Tag映射: " + event.getClass().getName());
    }

    /**
     * RocketMQ 默认 18 级延时：1s 5s 10s 30s 1m 2m 3m 4m 5m 6m 7m 8m 9m 10m 20m 30m 1h 2h。
     * 把业务秒数向上取整到不小于它的最近档位，保证不提前触发；消费端再以 expectedExpireAt 为准。
     */
    private int toDelayLevel(int delaySeconds) {
        if (delaySeconds <= 1) return 1;
        if (delaySeconds <= 5) return 2;
        if (delaySeconds <= 10) return 3;
        if (delaySeconds <= 30) return 4;
        if (delaySeconds <= 60) return 5;
        if (delaySeconds <= 2 * 60) return 6;
        if (delaySeconds <= 3 * 60) return 7;
        if (delaySeconds <= 4 * 60) return 8;
        if (delaySeconds <= 5 * 60) return 9;
        if (delaySeconds <= 6 * 60) return 10;
        if (delaySeconds <= 7 * 60) return 11;
        if (delaySeconds <= 8 * 60) return 12;
        if (delaySeconds <= 9 * 60) return 13;
        if (delaySeconds <= 10 * 60) return 14;
        if (delaySeconds <= 20 * 60) return 15;
        if (delaySeconds <= 30 * 60) return 16;
        if (delaySeconds <= 60 * 60) return 17;
        return 18;
    }
}
