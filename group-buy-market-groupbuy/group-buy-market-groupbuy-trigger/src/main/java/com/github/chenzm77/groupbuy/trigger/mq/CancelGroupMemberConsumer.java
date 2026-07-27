package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.CancelGroupMemberCommandDTO;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 取消团成员 MQ 消费者。
 * v2.0：cancelMember 从同步 RPC 改为 MQ 异步消费。
 */
@Component
@RocketMQMessageListener(topic = "groupbuy.command.topic",
        consumerGroup = "groupbuy-cancel-member-consumer")
public class CancelGroupMemberConsumer implements RocketMQListener<CancelGroupMemberCommandDTO> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(CancelGroupMemberCommandDTO message) {
        groupBuyApplicationService.cancelMember(message);
    }
}