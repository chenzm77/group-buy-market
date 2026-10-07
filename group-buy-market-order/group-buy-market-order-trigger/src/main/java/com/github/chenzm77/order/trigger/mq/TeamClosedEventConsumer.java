package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.app.integration.inbound.event.TeamClosedEventMessage;
import com.github.chenzm77.order.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * v2.1：groupbuy.event.topic:TeamClosed。
 * cancelOrderIds 未支付订单取消并释放；refundOrderIds 已支付订单创建系统退款。
 * 两个列表不可有交集；列表内去空去重；逐项隔离处理，全部处理完后有失败则抛异常让整条消息重试。
 */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.GROUPBUY_EVENT,
        selectorExpression = Constants.MqTag.TEAM_CLOSED,
        consumerGroup = "order-team-closed-v2")
public class TeamClosedEventConsumer implements RocketMQListener<TeamClosedEventMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(TeamClosedEventMessage m) {
        List<Long> cancelIds = distinctNonNull(m.getCancelOrderIds());
        List<Long> refundIds = distinctNonNull(m.getRefundOrderIds());

        // 两个列表不可有交集；有交集时记录并抛异常（避免同一订单被取消又被退款）
        Set<Long> cancelSet = new HashSet<>(cancelIds);
        List<Long> overlap = refundIds.stream().filter(cancelSet::contains).collect(Collectors.toList());
        if (!overlap.isEmpty()) {
            throw new IllegalArgumentException("TeamClosed cancelOrderIds 与 refundOrderIds 存在交集: " + overlap);
        }

        List<Throwable> failures = new ArrayList<>();
        for (Long orderId : cancelIds) {
            try {
                orderApplicationService.handleTimeoutCancel(orderId);
            } catch (Throwable e) {
                failures.add(e);
                log.error("TeamClosed cancel item failed, teamId={}, orderId={}", m.getTeamId(), orderId, e);
            }
        }
        for (Long orderId : refundIds) {
            try {
                orderApplicationService.handleTeamFailedRefund(orderId);
            } catch (Throwable e) {
                failures.add(e);
                log.error("TeamClosed refund item failed, teamId={}, orderId={}", m.getTeamId(), orderId, e);
            }
        }
        if (!failures.isEmpty()) {
            throw new RuntimeException("TeamClosed contains failed order items", failures.get(0));
        }
    }

    private List<Long> distinctNonNull(List<Long> ids) {
        if (ids == null) {
            return new ArrayList<>();
        }
        return ids.stream().filter(Objects::nonNull).distinct().collect(Collectors.toList());
    }
}
