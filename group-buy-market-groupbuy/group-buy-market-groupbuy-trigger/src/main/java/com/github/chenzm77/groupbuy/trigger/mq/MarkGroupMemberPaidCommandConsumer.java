package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.app.integration.inbound.command.MarkGroupMemberPaidCommandMessage;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_COMMAND,
        selectorExpression = Constants.MqTag.MARK_GROUP_MEMBER_PAID,
        consumerGroup = "groupbuy-member-paid-v2")
public class MarkGroupMemberPaidCommandConsumer implements RocketMQListener<MarkGroupMemberPaidCommandMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(MarkGroupMemberPaidCommandMessage message) {
        groupBuyApplicationService.memberPaid(message.getOrderId());
    }
}
