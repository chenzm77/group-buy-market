package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.GroupMemberPaidCommandDTO;
import com.github.chenzm77.groupbuy.app.integration.inbound.command.MarkGroupMemberPaidCommandMessage;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND,
        selectorExpression = Constants.MqTag.MARK_GROUP_MEMBER_PAID,
        consumerGroup = "groupbuy-member-paid-v2")
public class MarkGroupMemberPaidCommandConsumer implements RocketMQListener<MarkGroupMemberPaidCommandMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(MarkGroupMemberPaidCommandMessage message) {
        groupBuyApplicationService.memberPaid(GroupMemberPaidCommandDTO.builder()
                .orderId(message.getOrderId()).paidAt(message.getPaidAt()).build());
    }
}