package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupRequestDTO;
import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupResponseDTO;
import com.github.chenzm77.groupbuy.api.dto.TeamDTO;
import com.github.chenzm77.groupbuy.app.port.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.app.port.TeamRankingRepository;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class GroupBuyQueryApplicationService {
    private final ActivityStatsRepository stats;
    private final TeamRepository teams;
    private final TeamRankingRepository ranking;
    private final TeamRankingProjection projection;
    private final int candidateLimit;
    private final int displayLimit;

    public GroupBuyQueryApplicationService(ActivityStatsRepository stats, TeamRepository teams,
            TeamRankingRepository ranking, TeamRankingProjection projection,
            @Value("${groupbuy.ranking.candidate-limit:30}") int candidateLimit,
            @Value("${groupbuy.ranking.display-limit:10}") int displayLimit) {
        if (displayLimit < 1 || candidateLimit < displayLimit) throw new IllegalArgumentException("拼团推荐数量配置无效");
        this.stats = stats;
        this.teams = teams;
        this.ranking = ranking;
        this.projection = projection;
        this.candidateLimit = candidateLimit;
        this.displayLimit = displayLimit;
    }

    public ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request) {
        if (request == null || request.getActivityId() == null) return null;
        Long activityId = request.getActivityId();
        var activity = stats.queryByActivityId(activityId);
        long now = Instant.now().getEpochSecond();
        var candidates = new ArrayList<>(findCandidates(activityId, now));
        // stable sort 保留同分队伍打散后的顺序。
        Collections.shuffle(candidates);
        candidates.sort(Comparator.comparingInt(GroupTeam::remainingPayments));
        var recommended = candidates.stream().limit(displayLimit).map(this::toDTO).toList();
        return ShopDetailGroupResponseDTO.builder().activityId(activityId)
                .spuId(activity == null ? null : activity.getSpuId())
                .successTeamCount(activity == null ? 0 : activity.getSuccessTeamCount())
                .successMemberCount(activity == null ? 0 : activity.getSuccessMemberCount())
                .activeTeamCount(activity == null ? 0 : activity.getActiveTeamCount())
                .joinedMemberCount(activity == null ? 0 : activity.getJoinedMemberCount())
                .topWaitingTeams(recommended).build();
    }

    private List<GroupTeam> findCandidates(Long activityId, long now) {
        List<Long> ids;
        try {
            ids = ranking.getTopTeamIds(activityId, candidateLimit);
        } catch (RuntimeException unavailable) {
            log.warn("拼团推荐 Redis 查询失败 activityId={}", activityId, unavailable);
            return teams.findJoinable(activityId, now, candidateLimit);
        }
        if (ids.size() < displayLimit) return rebuild(activityId, now, ids, List.of());
        List<GroupTeam> candidates = teams.findByIds(ids);
        List<GroupTeam> eligible = candidates.stream().filter(team -> activityId.equals(team.getActivityId())
                && team.isJoinable(now)).toList();
        return eligible.size() >= displayLimit ? eligible : rebuild(activityId, now, ids, candidates);
    }

    private List<GroupTeam> rebuild(Long activityId, long now, List<Long> cachedIds, List<GroupTeam> candidates) {
        // 冷启动或候选不足时用 MySQL 补齐一批候选。
        List<GroupTeam> rebuilt = teams.findJoinable(activityId, now, candidateLimit);
        try {
            for (GroupTeam candidate : candidates) {
                if (!candidate.isJoinable(now)) projection.apply(candidate, now);
            }
            for (GroupTeam candidate : rebuilt) {
                if (!cachedIds.contains(candidate.getId())) projection.apply(candidate, now);
            }
        } catch (RuntimeException unavailable) {
            log.debug("拼团推荐重建将在后续查询重试 activityId={}", activityId, unavailable);
        }
        return rebuilt;
    }

    private TeamDTO toDTO(GroupTeam team) {
        return TeamDTO.builder().teamId(team.getId()).activityId(team.getActivityId()).leaderUserId(team.getLeaderUserId())
                .targetCount(team.getTargetCount()).lockedCount(team.getLockedCount()).paidCount(team.getPaidCount())
                .remainingCount(team.remainingCount()).status(team.getStatus()).expireTime(team.getExpireTime()).build();
    }
}
