package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.api.dto.CancelGroupMemberCommandDTO;
import com.github.chenzm77.groupbuy.api.dto.CloseTimeoutTeamCommandDTO;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class GroupEventConsumer {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    /** 团超时关团 */
    @Component
    @RocketMQMessageListener(topic = Constants.MqTopic.GROUP_TEAM_TIMEOUT,
            consumerGroup = "groupbuy-timeout-consumer")
    public class TeamTimeoutListener implements RocketMQListener<CloseTimeoutTeamCommandDTO> {
        @Override
        public void onMessage(CloseTimeoutTeamCommandDTO message) {
            groupBuyApplicationService.closeTimeoutTeam(message);
        }
    }

    /** 订单取消 → 取消团成员（来自订单服务的 MQ 命令） */
    @Component
    @RocketMQMessageListener(topic = "groupbuy.command.topic",
            consumerGroup = "groupbuy-cancel-member-consumer")
    public class CancelMemberListener implements RocketMQListener<CancelGroupMemberCommandDTO> {
        @Override
        public void onMessage(CancelGroupMemberCommandDTO message) {
            groupBuyApplicationService.cancelMember(message);
        }
    }
}
