package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.domain.event.TeamMemberReleasedEvent;
import com.github.chenzm77.groupbuy.trigger.mq.handler.TeamRankingProjectionHandler;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** v2.1：groupbuy.event.topic:TeamMemberReleased → TeamRanking 投影收口（ZSet 由领域同步维护，防重复投影） */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        selectorExpression = Constants.MqTag.TEAM_MEMBER_RELEASED,
        consumerGroup = "groupbuy-team-ranking-released-v1")
public class TeamMemberReleasedTeamRankingConsumer implements RocketMQListener<TeamMemberReleasedEvent> {

    @Resource
    private TeamRankingProjectionHandler handler;

    @Override
    public void onMessage(TeamMemberReleasedEvent message) {
        handler.onTeamMemberReleased(message);
    }
}
