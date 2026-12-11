package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.integration.inbound.event.TeamClosedEventMessage;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/** 订单服务按每笔订单自己的状态处理团解散。 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        selectorExpression = Constants.MqTag.TEAM_CLOSED,
        consumerGroup = "order-team-closed-v1")
public class TeamClosedEventConsumer implements RocketMQListener<TeamClosedEventMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(TeamClosedEventMessage message) {
        orderApplicationService.handleTeamClosed(message);
    }
}
