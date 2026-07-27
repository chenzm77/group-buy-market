package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.GroupMemberPaidCommandDTO;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 支付成功 MQ 消费者。
 * v2.0：memberPaid 从同步 RPC 改为 MQ 异步消费。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUP_MEMBER_PAID,
        consumerGroup = "groupbuy-member-paid-consumer")
public class GroupMemberPaidConsumer implements RocketMQListener<GroupMemberPaidCommandDTO> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(GroupMemberPaidCommandDTO message) {
        groupBuyApplicationService.memberPaid(message);
    }
}
