package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;

import java.util.function.Supplier;

public class GroupBuyProviderImpl implements GroupBuyProvider {

    private final Supplier<IGroupBuyService> selectedGroupBuyService;

    public GroupBuyProviderImpl(Supplier<IGroupBuyService> selectedGroupBuyService) {
        this.selectedGroupBuyService = selectedGroupBuyService;
    }

    @Override
    public GroupTryResult tryReserveGroupSeat(Long orderId, Long userId, Long spuId, Long activityId,
                                              String groupAction, Long targetTeamId, Integer targetCount, Long expireSeconds) {
        var resp = selectedGroupBuyService.get().tryReserveGroupSeat(
                    com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatRequestDTO.builder()
                            .orderId(orderId).userId(userId).spuId(spuId).activityId(activityId)
                            .groupAction(groupAction).targetTeamId(targetTeamId)
                            .targetCount(targetCount).expireSeconds(expireSeconds).build());
        return GroupTryResult.builder().orderId(resp.getOrderId()).teamId(resp.getTeamId())
                .teamMemberId(resp.getTeamMemberId()).role(resp.getRole()).status(resp.getStatus()).build();
    }

}
