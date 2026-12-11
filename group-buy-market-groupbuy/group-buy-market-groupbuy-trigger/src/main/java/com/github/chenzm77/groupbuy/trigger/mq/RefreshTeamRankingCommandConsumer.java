package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.app.integration.outbound.command.RefreshTeamRankingCommand;
import com.github.chenzm77.groupbuy.app.service.TeamRankingProjection;
import com.github.chenzm77.groupbuy.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND, selectorExpression = Constants.MqTag.REFRESH_TEAM_RANKING,
        consumerGroup = "groupbuy-refresh-team-ranking-v1")
public class RefreshTeamRankingCommandConsumer implements RocketMQListener<RefreshTeamRankingCommand> {
    private final TeamRankingProjection projection;

    @Override
    public void onMessage(RefreshTeamRankingCommand command) {
        projection.refresh(command.teamId());
    }
}
