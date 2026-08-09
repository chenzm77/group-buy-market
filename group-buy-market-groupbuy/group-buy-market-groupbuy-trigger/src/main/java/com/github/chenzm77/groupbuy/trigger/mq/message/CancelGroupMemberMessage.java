package com.github.chenzm77.groupbuy.trigger.mq.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * v2.1 MQ 契约：groupbuy.command.topic:CancelGroupMember（本地 consumer 模型）。
 * 与 contracts/mq/schema/groupbuy/CancelGroupMember-v1.json 一致，不共享 RPC DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CancelGroupMemberMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long teamId;
    private Long teamMemberId;
    private String reason;
}
