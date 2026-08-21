package com.github.chenzm77.groupbuy.app.integration.message;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 延时关闭超时团命令。MQ Tag: CloseExpiredTeam（v1）。
 * 要求 groupbuy 自己在到期后执行关团动作；延时投递由 Outbox 的 deliverAt 控制。
 * JSON 字段与原 CloseTimeoutTeamCommandDTO payload 完全相同（teamId, expectedExpireAt）。
 */
@Getter
@NoArgsConstructor
public class CloseExpiredTeamCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    /** 期望到期时间，epoch 毫秒；消费端校验当前时间是否到期 */
    private Long expectedExpireAt;

    public CloseExpiredTeamCommand(Long teamId, Long expectedExpireAt) {
        this.teamId = teamId;
        this.expectedExpireAt = expectedExpireAt;
    }
}
