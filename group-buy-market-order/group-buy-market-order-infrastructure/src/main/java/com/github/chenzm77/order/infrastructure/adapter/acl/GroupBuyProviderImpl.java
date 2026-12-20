package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatRequestDTO;
import com.github.chenzm77.order.app.acl.GroupBuyProvider;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public class GroupBuyProviderImpl implements GroupBuyProvider {

    private final Supplier<IGroupBuyService> selectedGroupBuyService;

    public GroupBuyProviderImpl(Supplier<IGroupBuyService> selectedGroupBuyService) {
        this.selectedGroupBuyService = selectedGroupBuyService;
    }

    @Override
    public CompletableFuture<GroupTryResult> tryReserveGroupSeatAsync(
            Long orderId, Long userId, Long spuId, Long activityId,
            String groupAction, Long targetTeamId, Integer targetCount, Long expireSeconds) {
        var request = TryReserveGroupSeatRequestDTO.builder()
                .orderId(orderId).userId(userId).spuId(spuId).activityId(activityId)
                .groupAction(groupAction).targetTeamId(targetTeamId)
                .targetCount(targetCount).expireSeconds(expireSeconds).build();
        IGroupBuyService groupBuyService = selectedGroupBuyService.get();
        return DubboAsyncCall.invoke(() -> groupBuyService.tryReserveGroupSeat(request),
                response -> GroupTryResult.builder()
                        .orderId(response.getOrderId()).teamId(response.getTeamId())
                        .teamMemberId(response.getTeamMemberId()).role(response.getRole())
                        .status(response.getStatus()).teamExpireTime(response.getTeamExpireTime()).build());
    }

}
