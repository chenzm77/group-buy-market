package com.github.chenzm77.groupbuy.trigger.mq.handler;

import com.github.chenzm77.groupbuy.domain.event.TeamClosedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamCreatedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamJoinedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamMemberReleasedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamSucceededEvent;
import com.github.chenzm77.groupbuy.domain.ranking.repository.TeamRankingRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1：TeamOpened 在本地事务提交后由 Outbox 事件建立排行榜项；其余变化由 Application
 * 在对应业务用例中维护 Redis 读模型。这里保留精确 Tag 的消费入口，但禁止重复投影。
 * 若未来改为纯事件驱动投影，需要先让事件携带每次变化后的权威剩余人数。
 */
@Slf4j
@Component
public class TeamRankingProjectionHandler {

    @Resource
    private TeamRankingRepository teamRankingRepository;

    public void onTeamOpened(TeamCreatedEvent event) {
        teamRankingRepository.addTeam(event.getActivityId(), event.getTeamId(), event.getTargetCount());
    }

    public void onTeamJoined(TeamJoinedEvent event) {
        log.debug("ranking: team joined teamId={} (maintained by application)", event.getTeamId());
    }

    public void onTeamMemberReleased(TeamMemberReleasedEvent event) {
        log.debug("ranking: member released teamId={} (maintained by application)", event.getTeamId());
    }

    public void onTeamSucceeded(TeamSucceededEvent event) {
        log.debug("ranking: team succeeded teamId={} (maintained by application)", event.getTeamId());
    }

    public void onTeamClosed(TeamClosedEvent event) {
        log.debug("ranking: team closed teamId={} (maintained by application)", event.getTeamId());
    }
}
