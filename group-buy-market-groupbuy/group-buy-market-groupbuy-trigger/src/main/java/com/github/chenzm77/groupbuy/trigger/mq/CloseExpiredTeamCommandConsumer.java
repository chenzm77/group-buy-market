package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.app.integration.inbound.command.CloseExpiredTeamCommandMessage;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND,
        selectorExpression = Constants.MqTag.CLOSE_EXPIRED_TEAM,
        consumerGroup = "groupbuy-close-expired-team-v1")
public class CloseExpiredTeamCommandConsumer implements RocketMQListener<CloseExpiredTeamCommandMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(CloseExpiredTeamCommandMessage message) {
        groupBuyApplicationService.closeTimeoutTeam(message.getTeamId(), message.getExpectedExpireAt());
    }
}
