package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.domain.event.*;
import com.github.chenzm77.groupbuy.domain.ranking.repository.TeamRankingRepository;
import com.github.chenzm77.groupbuy.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 拼团排名 ZSet 投影消费者。
 * 消费拼团领域事件，更新 Redis ZSet（可参团 team 排名）。
 * v2.0：由领域事件驱动更新，从 domain service 中解耦。
 */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        consumerGroup = "groupbuy-team-ranking-projection")
public class TeamRankingProjectionConsumer implements RocketMQListener<Object> {

    @Resource
    private TeamRankingRepository teamRankingRepository;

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
        teamRankingRepository.addTeam(event.getActivityId(), event.getTeamId(), event.getTargetCount());
        log.debug("ZSet: add team activityId={} teamId={}", event.getActivityId(), event.getTeamId());
    }

    private void handleTeamJoined(TeamJoinedEvent event) {
        if (event.getRemainingSlots() != null && event.getRemainingSlots() > 0) {
            teamRankingRepository.decrementScore(event.getActivityId(), event.getTeamId());
        }
        log.debug("ZSet: joined activityId={} teamId={}", event.getActivityId(), event.getTeamId());
    }

    private void handleTeamSucceeded(TeamSucceededEvent event) {
        teamRankingRepository.removeTeam(event.getActivityId(), event.getTeamId());
        log.debug("ZSet: remove succeeded team activityId={} teamId={}", event.getActivityId(), event.getTeamId());
    }

    private void handleTeamClosed(TeamClosedEvent event) {
        teamRankingRepository.removeTeam(event.getActivityId(), event.getTeamId());
        log.debug("ZSet: remove closed team activityId={} teamId={} reason={}",
                event.getActivityId(), event.getTeamId(), event.getReason());
    }
}
