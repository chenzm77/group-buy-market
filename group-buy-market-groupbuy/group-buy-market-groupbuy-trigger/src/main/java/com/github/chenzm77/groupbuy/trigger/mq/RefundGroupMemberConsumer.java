package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.RefundGroupMemberCommandDTO;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.trigger.mq.message.RefundGroupMemberMessage;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** v2.1：groupbuy.command.topic:RefundGroupMember（本地消息模型，不共享 RPC DTO） */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND,
        selectorExpression = Constants.MqTag.REFUND_GROUP_MEMBER,
        consumerGroup = "groupbuy-refund-member-v1")
public class RefundGroupMemberConsumer implements RocketMQListener<RefundGroupMemberMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(RefundGroupMemberMessage message) {
        groupBuyApplicationService.refundMember(RefundGroupMemberCommandDTO.builder()
                .refundId(message.getRefundId()).teamMemberId(message.getTeamMemberId())
                .orderId(message.getOrderId()).teamId(message.getTeamId()).reason(message.getReason())
                .build());
    }
}
