package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.CloseTimeoutTeamCommandDTO;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.trigger.mq.message.CloseExpiredTeamMessage;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** v2.1：groupbuy.command.topic:CloseExpiredTeam（本地消息模型，不共享 RPC DTO） */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND,
        selectorExpression = Constants.MqTag.CLOSE_EXPIRED_TEAM,
        consumerGroup = "groupbuy-close-expired-team-v1")
public class GroupTeamTimeoutConsumer implements RocketMQListener<CloseExpiredTeamMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(CloseExpiredTeamMessage message) {
        groupBuyApplicationService.closeTimeoutTeam(CloseTimeoutTeamCommandDTO.builder()
                .teamId(message.getTeamId()).expectedExpireAt(message.getExpectedExpireAt())
                .build());
    }
}
