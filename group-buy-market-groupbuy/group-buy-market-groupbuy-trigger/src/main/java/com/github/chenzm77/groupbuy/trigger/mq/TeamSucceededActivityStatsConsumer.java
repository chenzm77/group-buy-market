package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.domain.event.TeamSucceededEvent;
import com.github.chenzm77.groupbuy.trigger.mq.handler.ActivityStatsProjectionHandler;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** v2.1：groupbuy.event.topic:TeamSucceeded → ActivityStats 投影 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        selectorExpression = Constants.MqTag.TEAM_SUCCEEDED,
        consumerGroup = "groupbuy-activity-stats-succeeded-v2")
public class TeamSucceededActivityStatsConsumer implements RocketMQListener<TeamSucceededEvent> {

    @Resource
    private ActivityStatsProjectionHandler handler;

    @Override
    public void onMessage(TeamSucceededEvent message) {
        handler.onTeamSucceeded(message);
    }
}
