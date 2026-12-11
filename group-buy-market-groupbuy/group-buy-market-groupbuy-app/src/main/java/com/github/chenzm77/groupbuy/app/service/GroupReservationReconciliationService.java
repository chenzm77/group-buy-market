package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.groupbuy.app.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.groupbuy.domain.reservation.repository.GroupOrderReservationRepository;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import static com.github.chenzm77.groupbuy.types.common.Constants.MemberStatus.PENDING_ORDER;

@Slf4j
@Service
@RequiredArgsConstructor
public class GroupReservationReconciliationService {
    private static final int BATCH_SIZE = 100;
    private final GroupOrderReservationRepository reservations;
    private final TeamRepository teams;
    private final OrderCreationDecisionProvider orders;
    private final GroupReservationApplicationService reservationService;
    private final TeamApplicationService teamService;
    private Long afterCreatedAt;
    private Long afterOrderId;
    private Long afterTeamId;
    private long cutoff;

    public synchronized void reconcile() {
        if (afterOrderId == null) cutoff = Instant.now().getEpochSecond() - 60;
        var page = reservations.findTriedBefore(cutoff, afterCreatedAt, afterOrderId, BATCH_SIZE);
        for (var reservation : page) reconcileOne(reservation.getOrderId());
        afterCreatedAt = page.size() == BATCH_SIZE ? page.getLast().getCreateTime() : null;
        afterOrderId = page.size() == BATCH_SIZE ? page.getLast().getOrderId() : null;
    }

    public synchronized void scanExpiredTeams() {
        var page = teams.findExpiredTeamIds(Instant.now().getEpochSecond(), afterTeamId, BATCH_SIZE);
        for (Long teamId : page) {
            try {
                closeExpiredTeam(teamId);
            } catch (RuntimeException failure) {
                log.warn("关团等待重试 teamId={}", teamId, failure);
            }
        }
        afterTeamId = page.size() == BATCH_SIZE ? page.getLast() : null;
    }

    public void closeExpiredTeam(Long teamId) {
        long now = Instant.now().getEpochSecond();
        var team = teams.findById(teamId);
        if (team == null || !team.isForming() || !team.hasExpired(now)) return;
        // RPC 放在关团事务外。最终在团锁内确认所有预占均已收敛。
        for (var member : teams.findMembersByStatus(teamId, PENDING_ORDER)) {
            reconcileOne(member.getOrderId());
        }
        if (!teamService.closeExpiredTeam(teamId)) log.debug("关团等待下单决策 teamId={}", teamId);
    }

    private void reconcileOne(Long orderId) {
        try {
            var decision = orders.query(orderId);
            if (!decision.isFound()) return;
            if (decision.isCommitted()) reservationService.confirmOrderCreation(orderId);
            if (decision.isAborted()) reservationService.cancelOrderCreation(orderId);
        } catch (RuntimeException failure) {
            log.warn("拼团预占对账等待重试 orderId={}", orderId, failure);
        }
    }
}
