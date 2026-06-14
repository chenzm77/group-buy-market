package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.groupbuy.domain.event.DomainEventPublisher;
import com.github.chenzm77.groupbuy.domain.event.GroupTeamSuccessEvent;
import com.github.chenzm77.groupbuy.domain.service.GroupBuyDomainService;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
public class GroupBuyApplicationService {

    @Resource
    private GroupBuyDomainService groupBuyDomainService;
    @Resource
    private DomainEventPublisher domainEventPublisher;

    public ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request) {
        return groupBuyDomainService.serveForShopDetail(request.getActivityId());
    }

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
    public void bindOrder(BindGroupOrderCommandDTO request) {
        groupBuyDomainService.bindOrder(request.getTeamMemberId(), request.getOrderId());
    }

    @Transactional
    public void memberPaid(GroupMemberPaidCommandDTO request) {
        GroupTeam team = groupBuyDomainService.memberPaid(request.getTeamMemberId());
        if (team.isSuccess()) {
            domainEventPublisher.publish(new GroupTeamSuccessEvent(
                    team.getId(), team.getActivityId(), team.getSkuId(), team.getTargetCount()));
        }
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
        return groupBuyDomainService.closeTimeoutTeam(request.getTeamId());
    }
}
