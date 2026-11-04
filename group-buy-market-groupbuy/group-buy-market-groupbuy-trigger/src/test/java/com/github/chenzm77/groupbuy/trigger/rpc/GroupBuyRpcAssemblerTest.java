package com.github.chenzm77.groupbuy.trigger.rpc;

import com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatRequestDTO;
import com.github.chenzm77.groupbuy.app.model.result.GroupShopDetailResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GroupBuyRpcAssemblerTest {
    @Test
    void shopDetailPreservesStatsAndWaitingTeamsWhileAnAbsentActivityStaysNull() {
        assertNull(GroupBuyRpcAssembler.toShopDetail(null));
        var result = GroupShopDetailResult.builder().activityId(1L).spuId(2L)
                .successTeamCount(3).successMemberCount(4).activeTeamCount(5).joinedMemberCount(6)
                .topWaitingTeams(List.of(GroupTeam.builder().id(7L).activityId(1L).skuId(8L)
                        .leaderUserId(9L).targetCount(3).lockedCount(2).paidCount(1)
                        .status("FORMING").expireTime(100L).build())).build();

        var dto = GroupBuyRpcAssembler.toShopDetail(result);

        assertEquals(1L, dto.getActivityId());
        assertEquals(2L, dto.getSpuId());
        assertEquals(3, dto.getSuccessTeamCount());
        assertEquals(4, dto.getSuccessMemberCount());
        assertEquals(5, dto.getActiveTeamCount());
        assertEquals(6, dto.getJoinedMemberCount());
        assertEquals(7L, dto.getTopWaitingTeams().get(0).getTeamId());
        assertEquals(1, dto.getTopWaitingTeams().get(0).getRemainingCount());
        assertNull(GroupBuyRpcAssembler.toReservation(null));
    }

    @Test
    void reservationCommandKeepsAllTccInputs() {
        var request = TryReserveGroupSeatRequestDTO.builder().orderId(1L).userId(2L).spuId(3L)
                .activityId(4L).groupAction("JOIN_TEAM").targetTeamId(5L).targetCount(6)
                .expireSeconds(60L).build();
        var command = GroupBuyRpcAssembler.toReserveCommand(request);
        assertEquals(1L, command.getOrderId());
        assertEquals(2L, command.getUserId());
        assertEquals(3L, command.getSpuId());
        assertEquals(4L, command.getActivityId());
        assertEquals("JOIN_TEAM", command.getGroupAction());
        assertEquals(5L, command.getTargetTeamId());
        assertEquals(6, command.getTargetCount());
        assertEquals(60L, command.getExpireSeconds());
    }
}
