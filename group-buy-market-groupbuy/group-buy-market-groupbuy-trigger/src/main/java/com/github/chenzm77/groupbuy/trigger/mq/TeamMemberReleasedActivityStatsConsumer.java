package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.domain.event.TeamMemberReleasedEvent;
import com.github.chenzm77.groupbuy.trigger.mq.handler.ActivityStatsProjectionHandler;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** v2.1：groupbuy.event.topic:TeamMemberReleased → ActivityStats 投影（不回退公开统计） */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        selectorExpression = Constants.MqTag.TEAM_MEMBER_RELEASED,
        consumerGroup = "groupbuy-activity-stats-released-v1")
public class TeamMemberReleasedActivityStatsConsumer implements RocketMQListener<TeamMemberReleasedEvent> {

    @Resource
    private ActivityStatsProjectionHandler handler;

    @Override
    public void onMessage(TeamMemberReleasedEvent message) {
        handler.onTeamMemberReleased(message);
    }
}
