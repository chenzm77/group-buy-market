package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.CancelGroupMemberCommandDTO;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.trigger.mq.message.CancelGroupMemberMessage;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** v2.1：groupbuy.command.topic:CancelGroupMember（本地消息模型，不共享 RPC DTO） */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND,
        selectorExpression = Constants.MqTag.CANCEL_GROUP_MEMBER,
        consumerGroup = "groupbuy-cancel-member-v1")
public class CancelGroupMemberConsumer implements RocketMQListener<CancelGroupMemberMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(CancelGroupMemberMessage message) {
        groupBuyApplicationService.cancelMember(CancelGroupMemberCommandDTO.builder()
                .teamMemberId(message.getTeamMemberId()).orderId(message.getOrderId())
                .teamId(message.getTeamId()).reason(message.getReason())
                .build());
    }
}
