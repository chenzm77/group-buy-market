package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.CloseTimeoutTeamCommandDTO;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 团超时关团 MQ 消费者。
 * v2.0：closeTimeoutTeam 从同步 RPC 改为 MQ 异步消费。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUP_TEAM_TIMEOUT,
        consumerGroup = "groupbuy-timeout-consumer")
public class GroupTeamTimeoutConsumer implements RocketMQListener<CloseTimeoutTeamCommandDTO> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(CloseTimeoutTeamCommandDTO message) {
        groupBuyApplicationService.closeTimeoutTeam(message);
    }
}