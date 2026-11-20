package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.api.v1_0_0.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.v1_0_0.dto.*;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class GroupBuyProviderImpl implements GroupBuyProvider {

    @DubboReference(version = IGroupBuyService.VERSION, check = false, timeout = 3000, retries = 1)
    private IGroupBuyService groupBuyService;

    @Override
    public GroupTryResult tryReserveGroupSeat(Long orderId, Long userId, Long spuId, Long activityId,
                                              String groupAction, Long targetTeamId, Integer targetCount, Long expireSeconds) {
        var resp = groupBuyService.tryReserveGroupSeat(
                    com.github.chenzm77.groupbuy.api.v1_0_0.dto.TryReserveGroupSeatRequestDTO.builder()
                            .orderId(orderId).userId(userId).spuId(spuId).activityId(activityId)
                            .groupAction(groupAction).targetTeamId(targetTeamId)
                            .targetCount(targetCount).expireSeconds(expireSeconds).build());
        return GroupTryResult.builder().orderId(resp.getOrderId()).teamId(resp.getTeamId())
                .teamMemberId(resp.getTeamMemberId()).role(resp.getRole()).status(resp.getStatus()).build();
    }

}
