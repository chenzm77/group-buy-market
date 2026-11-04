package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.app.integration.inbound.command.RefundGroupMemberCommandMessage;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND,
        selectorExpression = Constants.MqTag.REFUND_GROUP_MEMBER,
        consumerGroup = "groupbuy-refund-member-v2")
public class RefundGroupMemberCommandConsumer implements RocketMQListener<RefundGroupMemberCommandMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(RefundGroupMemberCommandMessage message) {
        groupBuyApplicationService.refundMember(message.getOrderId(), message.getRefundId());
    }
}
