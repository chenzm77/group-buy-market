package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.GroupMemberPaidCommandDTO;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.trigger.mq.message.MarkGroupMemberPaidMessage;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** v2.1：groupbuy.command.topic:MarkGroupMemberPaid（本地消息模型，不共享 RPC DTO） */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND,
        selectorExpression = Constants.MqTag.MARK_GROUP_MEMBER_PAID,
        consumerGroup = "groupbuy-member-paid-v1")
public class GroupMemberPaidConsumer implements RocketMQListener<MarkGroupMemberPaidMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(MarkGroupMemberPaidMessage message) {
        groupBuyApplicationService.memberPaid(GroupMemberPaidCommandDTO.builder()
                .teamMemberId(message.getTeamMemberId()).orderId(message.getOrderId())
                .teamId(message.getTeamId()).paidAt(message.getPaidAt())
                .build());
    }
}
