package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import org.apache.dubbo.config.annotation.DubboReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class GroupBuyProviderImpl implements GroupBuyProvider {

    private static final Logger log = LoggerFactory.getLogger(GroupBuyProviderImpl.class);

    @DubboReference(version = "2.0.0", check = false)
    private IGroupBuyService groupBuyService;

    @Override
    public OccupyResult occupyTeamSeat(String requestId, Long userId, Long activityId, Long skuId,
                                       String groupAction, Long teamId, Integer targetCount, Long expireSeconds) {
        OccupyTeamSeatCommandDTO req = OccupyTeamSeatCommandDTO.builder()
                .requestId(requestId).userId(userId).activityId(activityId).skuId(skuId)
                .groupAction(groupAction).teamId(teamId)
                .targetCount(targetCount).expireSeconds(expireSeconds).build();
        OccupyTeamSeatResponseDTO resp = groupBuyService.occupyTeamSeat(req);
        return OccupyResult.builder()
                .teamId(resp.getTeamId()).teamMemberId(resp.getTeamMemberId()).role(resp.getRole()).build();
    }

    @Override
    public void bindOrder(Long teamMemberId, Long orderId) {
        groupBuyService.bindOrder(
                BindGroupOrderCommandDTO.builder().teamMemberId(teamMemberId).orderId(orderId).build());
    }

    @Override
    public void bindGroupOrder(String requestId, Long orderId) {
        groupBuyService.bindGroupOrder(
                BindGroupOrderRequestDTO.builder().requestId(requestId).orderId(orderId).build());
    }

    @Override
    public void cancelGroupReservation(String requestId, String reason) {
        groupBuyService.cancelGroupReservation(
                CancelGroupReservationRequestDTO.builder().requestId(requestId).reason(reason).build());
    }

    @Override
    public void memberPaid(Long teamMemberId) {
        // v2.0: memberPaid 已从 RPC 改为 MQ 异步消费，order 服务通过 MQ 通知 groupbuy 服务
        log.warn("memberPaid RPC deprecated in v2.0, use MQ instead. teamMemberId={}", teamMemberId);
    }
}
