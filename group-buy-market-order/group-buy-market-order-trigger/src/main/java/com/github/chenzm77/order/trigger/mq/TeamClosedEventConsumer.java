package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.integration.inbound.event.TeamClosedEventMessage;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * v2.1：groupbuy.event.topic:TeamClosed。
 * cancelOrderIds 未支付订单取消并释放；refundOrderIds 已支付订单创建系统退款。
 * 两个列表不可有交集；列表内去空去重；逐项隔离处理，全部处理完后有失败则抛异常让整条消息重试。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        selectorExpression = Constants.MqTag.TEAM_CLOSED,
        consumerGroup = "order-team-closed-v2")
public class TeamClosedEventConsumer implements RocketMQListener<TeamClosedEventMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(TeamClosedEventMessage message) {
        orderApplicationService.handleTeamClosed(message);
    }
}
