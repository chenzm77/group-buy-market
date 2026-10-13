package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class GroupBuyProviderImpl implements GroupBuyProvider {

    @DubboReference(version = "2.0.0", check = false, timeout = 3000, retries = 1)
    private IGroupBuyService groupBuyService;

    @Override
    public GroupTryResult tryReserveGroupSeat(Long orderId, Long userId, Long spuId, Long activityId,
                                              String groupAction, Long targetTeamId, Integer targetCount, Long expireSeconds) {
        var resp = groupBuyService.tryReserveGroupSeat(
                    com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatRequestDTO.builder()
                            .orderId(orderId).userId(userId).spuId(spuId).activityId(activityId)
                            .groupAction(groupAction).targetTeamId(targetTeamId)
                            .targetCount(targetCount).expireSeconds(expireSeconds).build());
        return GroupTryResult.builder().orderId(resp.getOrderId()).teamId(resp.getTeamId())
                .teamMemberId(resp.getTeamMemberId()).role(resp.getRole()).status(resp.getStatus()).build();
    }

}
