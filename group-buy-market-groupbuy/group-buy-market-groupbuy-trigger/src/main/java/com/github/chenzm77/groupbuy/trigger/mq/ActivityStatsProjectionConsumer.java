package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.domain.activity.repository.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.domain.event.*;
import com.github.chenzm77.groupbuy.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 活动动态统计投影消费者。
 * 消费拼团领域事件，更新 group_buy_activity_stats 表。
 * v2.0：CQRS 读模型，由领域事件驱动更新。
 */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        consumerGroup = "groupbuy-activity-stats-projection")
public class ActivityStatsProjectionConsumer implements RocketMQListener<Object> {

    @Resource
    private ActivityStatsRepository activityStatsRepository;

    @Override
    public void onMessage(Object message) {
        if (message instanceof TeamCreatedEvent) {
            handleTeamCreated((TeamCreatedEvent) message);
        } else if (message instanceof TeamJoinedEvent) {
            handleTeamJoined((TeamJoinedEvent) message);
        } else if (message instanceof TeamSucceededEvent) {
            handleTeamSucceeded((TeamSucceededEvent) message);
        } else if (message instanceof TeamClosedEvent) {
            handleTeamClosed((TeamClosedEvent) message);
        }
    }

    private void handleTeamCreated(TeamCreatedEvent event) {
        activityStatsRepository.initIfAbsent(event.getActivityId(), event.getSkuId());
        activityStatsRepository.increaseActiveTeam(event.getActivityId());
        activityStatsRepository.increaseJoinedMember(event.getActivityId());
        log.debug("Stats: TeamCreated activityId={}", event.getActivityId());
    }

    private void handleTeamJoined(TeamJoinedEvent event) {
        activityStatsRepository.increaseJoinedMember(event.getActivityId());
        log.debug("Stats: TeamJoined activityId={}", event.getActivityId());
    }

    private void handleTeamSucceeded(TeamSucceededEvent event) {
        activityStatsRepository.markTeamSuccess(event.getActivityId(), event.getTeamSize());
        log.debug("Stats: TeamSucceeded activityId={} teamSize={}", event.getActivityId(), event.getTeamSize());
    }

    private void handleTeamClosed(TeamClosedEvent event) {
        activityStatsRepository.decreaseActiveTeam(event.getActivityId());
        log.debug("Stats: TeamClosed activityId={} reason={}", event.getActivityId(), event.getReason());
    }
}
