package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.CancelGroupMemberCommandDTO;
import com.github.chenzm77.groupbuy.app.integration.inbound.command.CancelGroupMemberCommandMessage;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND,
        selectorExpression = Constants.MqTag.CANCEL_GROUP_MEMBER,
        consumerGroup = "groupbuy-cancel-member-v2")
public class CancelGroupMemberCommandConsumer implements RocketMQListener<CancelGroupMemberCommandMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(CancelGroupMemberCommandMessage message) {
        groupBuyApplicationService.cancelMember(CancelGroupMemberCommandDTO.builder()
                .orderId(message.getOrderId()).reason(message.getReason()).build());
    }
}