package com.github.chenzm77.groupbuy.app.integration.message;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.List;

/**
 * 团关闭/超时事件。MQ Tag: TeamClosed。
 * 携带需要订单服务处理的 orderId 列表：
 * - cancelOrderIds：下了单但未支付的，订单服务需取消订单
 * - refundOrderIds：已支付但团未成的，订单服务需退款
 * JSON 字段与原 domain.event.TeamClosedEvent 完全相同。
 */
@Getter
@NoArgsConstructor
public class TeamClosedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long activityId;
    private Long spuId;
    private String reason; // TIMEOUT / CANCELED
    private List<Long> cancelOrderIds;
    private List<Long> refundOrderIds;
    private Long occurredAt;

    public TeamClosedEvent(Long teamId, Long activityId, Long spuId, String reason,
                           List<Long> cancelOrderIds, List<Long> refundOrderIds, Long occurredAt) {
        super();
        this.teamId = teamId;
        this.activityId = activityId;
        this.spuId = spuId;
        this.reason = reason;
        this.cancelOrderIds = cancelOrderIds == null ? Collections.emptyList() : cancelOrderIds;
        this.refundOrderIds = refundOrderIds == null ? Collections.emptyList() : refundOrderIds;
        this.occurredAt = occurredAt;
    }
}
