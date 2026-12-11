package com.github.chenzm77.groupbuy.infrastructure.adapter.repository;

import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.domain.reservation.repository.GroupOrderReservationRepository;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.TeamMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupOrderReservationPO;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class GroupOrderReservationRepositoryImpl implements GroupOrderReservationRepository {

    @Resource
    private TeamMapper teamMapper;

    @Override
    public GroupOrderReservation findByOrderId(Long orderId) {
        return toEntity(teamMapper.selectGroupOrderReservationByOrderId(orderId));
    }

    @Override
    public GroupOrderReservation findByOrderIdForUpdate(Long orderId) {
        return toEntity(teamMapper.selectGroupOrderReservationByOrderIdForUpdate(orderId));
    }

    @Override
    public GroupOrderReservation createOrLock(GroupOrderReservation reservation) {
        teamMapper.insertOrLockGroupOrderReservation(toPO(reservation));
        return findByOrderIdForUpdate(reservation.getOrderId());
    }

    @Override
    public int bindResourcesCas(Long id, Long teamId, Long teamMemberId, Long expectedVersion) {
        return teamMapper.bindGroupOrderReservationResources(id, teamId, teamMemberId, expectedVersion);
    }

    @Override
    public int updateStatusCasVersion(Long id, String expectedStatus, String targetStatus, Long expectedVersion) {
        return teamMapper.updateGroupOrderReservationStatusCas(id, expectedStatus, targetStatus, expectedVersion);
    }

    @Override
    public List<GroupOrderReservation> findTriedBefore(long beforeSeconds, Long afterCreatedAt, Long afterOrderId, int limit) {
        List<GroupOrderReservationPO> pos = teamMapper.selectGroupOrderReservationTriedBefore(beforeSeconds, afterCreatedAt, afterOrderId, limit);
        if (pos == null || pos.isEmpty()) return Collections.emptyList();
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    private GroupOrderReservation toEntity(GroupOrderReservationPO p) {
        if (p == null) return null;
        return GroupOrderReservation.builder()
                .orderId(p.getOrderId()).spuId(p.getSpuId()).activityId(p.getActivityId())
                .userId(p.getUserId()).groupAction(p.getGroupAction()).targetTeamId(p.getTargetTeamId())
                .targetCount(p.getTargetCount()).expireSeconds(p.getExpireSeconds()).teamId(p.getTeamId())
                .teamMemberId(p.getTeamMemberId()).resourceFingerprint(p.getResourceFingerprint())
                .status(p.getStatus()).cancelReason(p.getCancelReason()).version(p.getVersion())
                .createTime(p.getCreateTime()).updateTime(p.getUpdateTime())
                .build();
    }

    private GroupOrderReservationPO toPO(GroupOrderReservation r) {
        GroupOrderReservationPO p = new GroupOrderReservationPO();
        p.setOrderId(r.getOrderId()); p.setSpuId(r.getSpuId());
        p.setActivityId(r.getActivityId()); p.setUserId(r.getUserId()); p.setGroupAction(r.getGroupAction());
        p.setTargetTeamId(r.getTargetTeamId()); p.setTargetCount(r.getTargetCount());
        p.setExpireSeconds(r.getExpireSeconds()); p.setTeamId(r.getTeamId()); p.setTeamMemberId(r.getTeamMemberId());
        p.setResourceFingerprint(r.getResourceFingerprint()); p.setStatus(r.getStatus());
        p.setCancelReason(r.getCancelReason()); p.setVersion(r.getVersion());
        p.setCreateTime(r.getCreateTime()); p.setUpdateTime(r.getUpdateTime());
        return p;
    }
}
