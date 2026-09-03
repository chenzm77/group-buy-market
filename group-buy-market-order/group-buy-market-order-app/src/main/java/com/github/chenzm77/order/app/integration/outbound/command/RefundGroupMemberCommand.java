package com.github.chenzm77.order.app.integration.outbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** v2：groupbuy.command.topic:RefundGroupMember（按 orderId，team/member 从 Reservation 读取） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefundGroupMemberCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private String refundId;
    private Long orderId;
    private String reason;
}
