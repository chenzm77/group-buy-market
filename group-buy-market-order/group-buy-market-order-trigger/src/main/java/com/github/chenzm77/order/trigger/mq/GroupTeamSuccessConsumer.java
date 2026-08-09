package com.github.chenzm77.order.trigger.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.infrastructure.adapter.consume.MqConsumeGuard;
import com.github.chenzm77.order.infrastructure.adapter.consume.MqConsumeStatus;
import com.github.chenzm77.order.trigger.mq.message.TeamSucceededMessage;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.List;

/**
 * v2.1：groupbuy.event.topic:TeamSucceeded，对每个已绑定订单推进 WAIT_SHIP。
 * 消费幂等：按团队事件 msgId 幂等（一个团事件 = 一批订单，只处理一次）。
 */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        selectorExpression = Constants.MqTag.TEAM_SUCCEEDED,
        consumerGroup = "order-team-succeeded-v1")
public class GroupTeamSuccessConsumer implements RocketMQListener<MessageExt> {

    public static final String CONSUMER_GROUP = "order-team-succeeded-v1";
    public static final String MESSAGE_TYPE = "TeamSucceeded";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Resource
    private OrderApplicationService orderApplicationService;

    @Resource
    private MqConsumeGuard consumeGuard;

    @Override
    public void onMessage(MessageExt msg) {
        String msgId = msg.getMsgId();
        if (!consumeGuard.tryConsume(CONSUMER_GROUP, msgId, MESSAGE_TYPE)) {
            return;
        }
        try {
            TeamSucceededMessage m = MAPPER.readValue(msg.getBody(), TeamSucceededMessage.class);
            List<Long> orderIds = m.getOrderIds();
            if (orderIds != null) {
                for (Long orderId : orderIds) {
                    if (orderId != null) {
                        orderApplicationService.handleGroupSuccessForOrder(orderId);
                    }
                }
            }
            consumeGuard.markSuccess(CONSUMER_GROUP, msgId);
        } catch (AppException e) {
            consumeGuard.markFailed(CONSUMER_GROUP, msgId, MqConsumeStatus.DEAD, e.getMessage());
            log.warn("TeamSucceeded dead msgId={} msg={}", msgId, e.getMessage());
        } catch (Exception e) {
            consumeGuard.markFailed(CONSUMER_GROUP, msgId, MqConsumeStatus.RETRYABLE_FAILED, e.getMessage());
            throw new RuntimeException(e);
        }
    }
}
