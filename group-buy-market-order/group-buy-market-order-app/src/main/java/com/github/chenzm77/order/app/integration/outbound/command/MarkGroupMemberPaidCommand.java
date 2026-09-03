package com.github.chenzm77.order.app.integration.outbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** v2：groupbuy.command.topic:MarkGroupMemberPaid（按 orderId，team/member 从 Reservation 读取） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MarkGroupMemberPaidCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long paidAt;
}
