package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.RefundGroupMemberCommandDTO;
import com.github.chenzm77.groupbuy.app.integration.inbound.command.RefundGroupMemberCommandMessage;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND,
        selectorExpression = Constants.MqTag.REFUND_GROUP_MEMBER,
        consumerGroup = "groupbuy-refund-member-v2")
public class RefundGroupMemberCommandConsumer implements RocketMQListener<RefundGroupMemberCommandMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(RefundGroupMemberCommandMessage message) {
        groupBuyApplicationService.refundMember(RefundGroupMemberCommandDTO.builder()
                .refundId(message.getRefundId()).orderId(message.getOrderId()).reason(message.getReason()).build());
    }
}