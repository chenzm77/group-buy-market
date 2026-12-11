package com.github.chenzm77.groupbuy.domain.reservation.repository;

import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;

import java.util.List;

/** 订单级拼团预留仓储 */
public interface GroupOrderReservationRepository {

    GroupOrderReservation findByOrderId(Long orderId);

    GroupOrderReservation findByOrderIdForUpdate(Long orderId);

    GroupOrderReservation createOrLock(GroupOrderReservation reservation);

    /** 首次 Try 创建完 Team/Member 后，在同一事务内回填资源标识 */
    int bindResourcesCas(Long id, Long teamId, Long teamMemberId, Long expectedVersion);

    int updateStatusCasVersion(Long id, String expectedStatus, String targetStatus, Long expectedVersion);

    List<GroupOrderReservation> findTriedBefore(long beforeSeconds, Long afterCreatedAt, Long afterOrderId, int limit);
}
