package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class GroupBuyProviderImpl implements GroupBuyProvider {

    @DubboReference(version = "1.0.0")
    private IGroupBuyService groupBuyService;

    @Override
    public OccupyResult occupyTeamSeat(String requestId, Long userId, Long activityId, Long skuId,
                                       String groupAction, Long teamId, Integer targetCount, Long expireSeconds) {
        OccupyTeamSeatCommandDTO req = OccupyTeamSeatCommandDTO.builder()
                .requestId(requestId).userId(userId).activityId(activityId).skuId(skuId)
                .groupAction(groupAction).teamId(teamId)
                .targetCount(targetCount).expireSeconds(expireSeconds).build();
        var resp = groupBuyService.occupyTeamSeat(req);
        if (!ResponseCode.SUCCESS.getCode().equals(resp.getCode())) {
            throw new AppException(resp.getCode(), resp.getMsg());
        }
        var d = resp.getData();
        return OccupyResult.builder()
                .teamId(d.getTeamId()).teamMemberId(d.getTeamMemberId()).role(d.getRole()).build();
    }

    @Override
    public void bindOrder(Long teamMemberId, Long orderId) {
        groupBuyService.bindOrder(
                BindGroupOrderCommandDTO.builder()
                        .teamMemberId(teamMemberId).orderId(orderId).build());
    }

    @Override
    public void cancelMember(Long teamMemberId) {
        groupBuyService.cancelMember(
                CancelGroupMemberCommandDTO.builder().teamMemberId(teamMemberId).build());
    }
}
