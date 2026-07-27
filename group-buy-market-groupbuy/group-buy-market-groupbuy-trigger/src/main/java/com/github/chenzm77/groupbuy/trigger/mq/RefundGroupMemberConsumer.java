package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.RefundGroupMemberCommandDTO;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 退款团成员 MQ 消费者。
 * v2.0：refundMember 从同步 RPC 改为 MQ 异步消费。
 */
@Component
@RocketMQMessageListener(topic = "groupbuy.command.topic",
        consumerGroup = "groupbuy-refund-member-consumer")
public class RefundGroupMemberConsumer implements RocketMQListener<RefundGroupMemberCommandDTO> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(RefundGroupMemberCommandDTO message) {
        groupBuyApplicationService.refundMember(message);
    }
}
