package com.github.chenzm77.groupbuy.app.integration.outbound.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 该团未达成。Order 根据自己的订单状态决定关闭或退款。 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class TeamClosedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long activityId;
    private Long spuId;
    private String reason;
    private List<Long> orderIds;
    private Long occurredAt;
}
