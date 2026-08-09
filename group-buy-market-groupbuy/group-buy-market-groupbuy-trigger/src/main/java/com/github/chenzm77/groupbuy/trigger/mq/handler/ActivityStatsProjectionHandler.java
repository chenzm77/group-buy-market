package com.github.chenzm77.groupbuy.trigger.mq.handler;

import com.github.chenzm77.groupbuy.domain.activity.repository.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.domain.event.TeamClosedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamCreatedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamJoinedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamMemberReleasedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamSucceededEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1：活动动态统计读模型投影（CQRS，MQ 为唯一更新源；领域不直接写 stats）。
 * 由 5 个精确 Tag 的消费方调用。TeamMemberReleased：previousStatus=PENDING_ORDER 时公开投影不得"反向加回"，不更新。
 */
@Slf4j
@Component
public class ActivityStatsProjectionHandler {

    @Resource
    private ActivityStatsRepository activityStatsRepository;

    public void onTeamOpened(TeamCreatedEvent event) {
        activityStatsRepository.initIfAbsent(event.getActivityId(), event.getSkuId());
        activityStatsRepository.increaseActiveTeam(event.getActivityId());
        activityStatsRepository.increaseJoinedMember(event.getActivityId());
    }

    public void onTeamJoined(TeamJoinedEvent event) {
        activityStatsRepository.increaseJoinedMember(event.getActivityId());
    }

    /** 释放：不回退 joined 计数（防止公开统计反向加回） */
    public void onTeamMemberReleased(TeamMemberReleasedEvent event) {
        log.debug("stats: member released teamId={} previousStatus={} reason={} (no reverse)",
                event.getTeamId(), event.getPreviousStatus(), event.getReason());
    }

    public void onTeamSucceeded(TeamSucceededEvent event) {
        activityStatsRepository.markTeamSuccess(event.getActivityId(), event.getTeamSize());
    }

    public void onTeamClosed(TeamClosedEvent event) {
        activityStatsRepository.decreaseActiveTeam(event.getActivityId());
    }
}
