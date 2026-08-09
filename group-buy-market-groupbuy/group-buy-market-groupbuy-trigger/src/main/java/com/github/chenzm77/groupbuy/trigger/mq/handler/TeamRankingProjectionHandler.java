package com.github.chenzm77.groupbuy.trigger.mq.handler;

import com.github.chenzm77.groupbuy.domain.event.TeamClosedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamCreatedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamJoinedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamMemberReleasedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamSucceededEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * v2.1：TeamRanking（Redis ZSet）由领域命令同步维护（occupySeat/memberPaid/cancelGroupReservation
 * 内直接增删 ZSet），MQ 投影 consumer 仅为精确 Tag 收口、防止重复投影，故这里不重复更新。
 * 若未来改为纯事件驱动投影，把同步更新迁入本 handler 并在领域侧移除即可。
 */
@Slf4j
@Component
public class TeamRankingProjectionHandler {

    public void onTeamOpened(TeamCreatedEvent event) {
        log.debug("ranking: team opened teamId={} (maintained by domain)", event.getTeamId());
    }

    public void onTeamJoined(TeamJoinedEvent event) {
        log.debug("ranking: team joined teamId={} (maintained by domain)", event.getTeamId());
    }

    public void onTeamMemberReleased(TeamMemberReleasedEvent event) {
        log.debug("ranking: member released teamId={} (maintained by domain)", event.getTeamId());
    }

    public void onTeamSucceeded(TeamSucceededEvent event) {
        log.debug("ranking: team succeeded teamId={} (maintained by domain)", event.getTeamId());
    }

    public void onTeamClosed(TeamClosedEvent event) {
        log.debug("ranking: team closed teamId={} (maintained by domain)", event.getTeamId());
    }
}
