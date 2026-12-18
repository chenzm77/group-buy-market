package com.github.chenzm77.groupbuy.app.integration.inbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** v2.1 MQ 契约：groupbuy-command-topic:CloseExpiredTeam（本地 consumer 模型）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloseExpiredTeamCommandMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long expectedExpireAt;
}