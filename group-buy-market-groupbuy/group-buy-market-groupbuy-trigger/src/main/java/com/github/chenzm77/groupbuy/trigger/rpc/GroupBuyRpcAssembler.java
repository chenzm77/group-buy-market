package com.github.chenzm77.groupbuy.trigger.rpc;

import com.github.chenzm77.groupbuy.api.dto.GroupReservationDTO;
import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupResponseDTO;
import com.github.chenzm77.groupbuy.api.dto.TeamDTO;
import com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatRequestDTO;
import com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatResponseDTO;
import com.github.chenzm77.groupbuy.app.model.result.GroupShopDetailResult;
import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveCommand;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;

import java.util.stream.Collectors;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class GroupBuyRpcAssembler {

    private GroupBuyRpcAssembler() {
    }

    static TeamDTO toTeamDTO(GroupTeam team) {
        return TeamDTO.builder().teamId(team.getId()).activityId(team.getActivityId())
                .skuId(team.getSkuId()).leaderUserId(team.getLeaderUserId())
                .targetCount(team.getTargetCount()).lockedCount(team.getLockedCount())
                .paidCount(team.getPaidCount()).remainingCount(team.remainingCount())
                .status(team.getStatus()).expireTime(team.getExpireTime()).build();
    }

    static ShopDetailGroupResponseDTO toShopDetail(GroupShopDetailResult result) {
        if (result == null) return null;
        return ShopDetailGroupResponseDTO.builder().activityId(result.getActivityId()).spuId(result.getSpuId())
                .successTeamCount(result.getSuccessTeamCount()).successMemberCount(result.getSuccessMemberCount())
                .activeTeamCount(result.getActiveTeamCount()).joinedMemberCount(result.getJoinedMemberCount())
                .topWaitingTeams(result.getTopWaitingTeams().stream()
                        .map(GroupBuyRpcAssembler::toTeamDTO).collect(Collectors.toList())).build();
    }

    static TryReserveCommand toReserveCommand(TryReserveGroupSeatRequestDTO request) {

        return TryReserveCommand.builder()
                .orderId(request.getOrderId()).userId(request.getUserId()).spuId(request.getSpuId())
                .activityId(request.getActivityId()).groupAction(request.getGroupAction())
                .targetTeamId(request.getTargetTeamId()).targetCount(request.getTargetCount())
                .expireSeconds(request.getExpireSeconds()).build();
    }

    static TryReserveGroupSeatResponseDTO toReserveResponse(TryReserveResult result) {
        return TryReserveGroupSeatResponseDTO.builder()
                .orderId(result.getOrderId()).teamId(result.getTeamId())
                .teamMemberId(result.getTeamMemberId()).role(result.getRole())
                .status(result.getStatus()).build();
    }

    static GroupReservationDTO toReservation(GroupOrderReservation reservation) {
        if (reservation == null) return null;
        return GroupReservationDTO.builder().teamId(reservation.getTeamId())
                .teamMemberId(reservation.getTeamMemberId()).status(reservation.getStatus()).build();
    }
}

