package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.groupbuy.app.integration.outbound.command.RefreshTeamRankingCommand;
import com.github.chenzm77.groupbuy.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.groupbuy.app.port.TeamRankingRepository;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import static com.github.chenzm77.groupbuy.types.common.Constants.MqTag.REFRESH_TEAM_RANKING;
import static com.github.chenzm77.groupbuy.types.common.Constants.MqTopic.GROUPBUY_COMMAND;

@Service
@RequiredArgsConstructor
public class TeamRankingProjection {
    private final IntegrationMessagePublisher publisher;
    private final TeamRepository teams;
    private final TeamRankingRepository ranking;

    public void schedule(GroupTeam team) {
        String key = team.getId().toString();
        publisher.publish(GROUPBUY_COMMAND, REFRESH_TEAM_RANKING, new RefreshTeamRankingCommand(team.getId()),
                key, REFRESH_TEAM_RANKING + ":" + key + ":" + team.getVersion(), key);
    }

    public void refresh(Long teamId) {
        GroupTeam team = teams.findById(teamId);
        if (team != null) apply(team, Instant.now().getEpochSecond());
    }

    void apply(GroupTeam team, long now) {
        Integer score = team.isJoinable(now) ? team.remainingPayments() : null;
        ranking.apply(team.getActivityId(), team.getId(), team.getVersion(), score);
    }
}
