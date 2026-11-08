package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.integration.inbound.event.TeamSucceededEventMessage;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * v2.1：groupbuy.event.topic:TeamSucceeded，逐订单成团推进（批量项逐项隔离）。
 * 一个订单异常不跳过后续订单；处理完所有订单后若有失败则抛异常让整条消息重试，
 * 已成功订单在重试时依靠订单状态 no-op。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        selectorExpression = Constants.MqTag.TEAM_SUCCEEDED,
        consumerGroup = "order-team-succeeded-v2")
public class TeamSucceededEventConsumer implements RocketMQListener<TeamSucceededEventMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(TeamSucceededEventMessage message) {
        orderApplicationService.handleTeamSucceeded(message);
    }
}
