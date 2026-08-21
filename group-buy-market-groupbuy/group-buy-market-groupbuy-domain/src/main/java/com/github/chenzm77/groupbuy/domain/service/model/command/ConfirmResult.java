package com.github.chenzm77.groupbuy.domain.service.model.command;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

/**
 * 创建 Confirm 领域结果：RESERVED -> CONFIRMED。
 * Application 据此维护 TeamRanking 读模型并构造对外集成事件：
 * - OPEN_TEAM：Application 同步维护活动统计/ZSet，并写入延时 CloseExpiredTeamCommand
 * - JOIN_TEAM：Application 同步维护活动统计
 * 重复 Confirm 返回 null，不重复改资源、不重复发消息。
 */
@Getter
@Builder
@AllArgsConstructor
public class ConfirmResult {
    private final GroupTeam team;
    private final TeamMember member;
    /** OPEN_TEAM / JOIN_TEAM */
    private final String groupAction;
    /** 开团 Confirm 后团正式开放的到期时间（epoch 秒）；参团为 null。 */
    private final Long expireAtEpochSecond;
}
