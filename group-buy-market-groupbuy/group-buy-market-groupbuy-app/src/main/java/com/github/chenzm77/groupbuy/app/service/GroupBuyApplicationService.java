package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.groupbuy.domain.service.GroupBuyDomainService;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.List;

@Service
public class GroupBuyApplicationService {

    @Resource
    private GroupBuyDomainService groupBuyDomainService;

    /** PENDING_ORDER 幽灵占位短超时（秒），默认 5 分钟 */
    private static final long PENDING_ORDER_TIMEOUT_SECONDS = 5 * 60;

    public ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request) {
        return groupBuyDomainService.serveForShopDetail(request.getActivityId());
    }

    // ===== v2.1 对称预留接口 =====

    @Transactional
    public OccupyTeamSeatResponseDTO occupyTeamSeat(OccupyTeamSeatCommandDTO request) {
        TeamMember member = groupBuyDomainService.occupyTeamSeat(
                request.getRequestId(), request.getUserId(), request.getActivityId(), request.getSkuId(),
                request.getGroupAction(), request.getTeamId(), request.getTargetCount(), request.getExpireSeconds());
        return OccupyTeamSeatResponseDTO.builder()
                .requestId(member.getRequestId()).teamId(member.getTeamId())
                .teamMemberId(member.getId()).role(member.getRole()).success(true).build();
    }

    @Transactional
    public void bindGroupOrder(BindGroupOrderRequestDTO request) {
        groupBuyDomainService.bindGroupOrder(request.getRequestId(), request.getOrderId());
    }

    @Transactional
    public void cancelGroupReservation(CancelGroupReservationRequestDTO request) {
        groupBuyDomainService.cancelGroupReservation(request.getRequestId(), request.getReason());
    }

    public GroupReservationDTO queryGroupReservation(QueryGroupReservationRequestDTO request) {
        TeamMember m = groupBuyDomainService.queryGroupReservation(request.getRequestId());
        if (m == null) {
            return null;
        }
        return GroupReservationDTO.builder()
                .requestId(m.getRequestId()).teamId(m.getTeamId()).teamMemberId(m.getId())
                .role(m.getRole()).status(m.getStatus()).build();
    }

    /** PENDING_ORDER 短超时扫描：取消幽灵占位并释放团位 */
    @Transactional
    public void scanExpiredPendingOrders() {
        long deadline = Instant.now().getEpochSecond() - PENDING_ORDER_TIMEOUT_SECONDS;
        List<Long> memberIds = groupBuyDomainService.findExpiredPendingOrderMemberIds(deadline);
        for (Long memberId : memberIds) {
            TeamMember m = groupBuyDomainService.findMemberById(memberId);
            if (m != null && m.getRequestId() != null) {
                groupBuyDomainService.cancelGroupReservation(m.getRequestId(), "PENDING_ORDER_TIMEOUT");
            }
        }
    }

    // ===== 旧接口（委托新接口） =====

    @Transactional
    public void bindOrder(BindGroupOrderCommandDTO request) {
        groupBuyDomainService.bindOrder(request.getTeamMemberId(), request.getOrderId());
    }

    @Transactional
    public void memberPaid(GroupMemberPaidCommandDTO request) {
        groupBuyDomainService.memberPaid(request.getTeamMemberId());
    }

    @Transactional
    public void cancelMember(CancelGroupMemberCommandDTO request) {
        groupBuyDomainService.cancelMember(request.getTeamMemberId());
    }

    @Transactional
    public void refundMember(RefundGroupMemberCommandDTO request) {
        groupBuyDomainService.refundMember(request.getRefundId(), request.getTeamMemberId());
    }

    @Transactional
    public GroupTeam closeTimeoutTeam(CloseTimeoutTeamCommandDTO request) {
        if (request.getExpectedExpireAt() != null
                && Instant.now().toEpochMilli() < request.getExpectedExpireAt()) {
            return null;
        }
        return groupBuyDomainService.closeTimeoutTeam(request.getTeamId());
    }

    @Transactional
    public void scanExpiredTeams() {
        long now = Instant.now().getEpochSecond();
        List<Long> teamIds = groupBuyDomainService.findExpiredTeamIds(now);
        for (Long teamId : teamIds) {
            groupBuyDomainService.closeTimeoutTeam(teamId);
        }
    }
}
