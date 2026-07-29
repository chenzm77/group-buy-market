package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;

import java.util.Collections;
import java.util.List;

/**
 * 团关闭/超时事件。
 * 携带需要订单服务处理的 orderId 列表。
 * - cancelOrderIds：下了单但未支付的，订单服务需取消订单
 * - refundOrderIds：已支付但团未成的，订单服务需退款
 */
@Getter
public class TeamClosedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long teamId;
    private final Long activityId;
    private final Long skuId;
    private final String reason; // TIMEOUT / CANCELED
    private final List<Long> cancelOrderIds;
    private final List<Long> refundOrderIds;

    public TeamClosedEvent(Long teamId, Long activityId, Long skuId, String reason,
                           List<Long> cancelOrderIds, List<Long> refundOrderIds) {
        super();
        this.teamId = teamId;
        this.activityId = activityId;
        this.skuId = skuId;
        this.reason = reason;
        this.cancelOrderIds = cancelOrderIds == null ? Collections.emptyList() : cancelOrderIds;
        this.refundOrderIds = refundOrderIds == null ? Collections.emptyList() : refundOrderIds;
    }
}
