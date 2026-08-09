package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.domain.event.TeamClosedEvent;
import com.github.chenzm77.groupbuy.trigger.mq.handler.ActivityStatsProjectionHandler;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** v2.1：groupbuy.event.topic:TeamClosed → ActivityStats 投影 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        selectorExpression = Constants.MqTag.TEAM_CLOSED,
        consumerGroup = "groupbuy-activity-stats-closed-v1")
public class TeamClosedActivityStatsConsumer implements RocketMQListener<TeamClosedEvent> {

    @Resource
    private ActivityStatsProjectionHandler handler;

    @Override
    public void onMessage(TeamClosedEvent message) {
        handler.onTeamClosed(message);
    }
}
