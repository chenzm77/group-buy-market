package com.github.chenzm77.groupbuy.domain.team.model.aggregate;

import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 阶段 0：拼团团状态机测试（WAIT_LEADER_ORDER→FORMING→SUCCESS/FAILED_TIMEOUT） */
class GroupTeamTest {

    private GroupTeam newTeam(int targetCount) {
        GroupTeam team = GroupTeam.builder()
                .activityId(1L).spuId(2L).leaderUserId(100L).targetCount(targetCount).build();
        team.open(900L);
        return team;
    }

    @Test
    void open_goesWaitLeaderOrder() {
        GroupTeam team = newTeam(3);
        assertEquals(Constants.TeamStatus.WAIT_LEADER_ORDER, team.getStatus());
        assertEquals(1, team.getLockedCount());
    }

    @Test
    void toForming() {
        GroupTeam team = newTeam(3);
        team.toForming();
        assertEquals(Constants.TeamStatus.FORMING, team.getStatus());
    }

    @Test
    void memberPaid_toTarget_success() {
        GroupTeam team = newTeam(2); // 需 2 人：leader + 1 成员均支付
        team.toForming();
        team.memberPaid();
        assertFalse(team.isSuccess());
        team.occupySeat();
        team.memberPaid(); // 满员
        assertTrue(team.isSuccess());
        assertEquals(Constants.TeamStatus.SUCCESS, team.getStatus());
    }

    @Test
    void memberPaid_underTarget_stillForming() {
        GroupTeam team = newTeam(3);
        team.toForming();
        team.memberPaid();
        assertEquals(Constants.TeamStatus.FORMING, team.getStatus());
    }

    @Test
    void timeout_nonSuccess_failedTimeout() {
        GroupTeam team = newTeam(3);
        team.toForming();
        team.timeout();
        assertEquals(Constants.TeamStatus.FAILED_TIMEOUT, team.getStatus());
    }

    @Test
    void occupySeat_whenFull_throws() {
        GroupTeam team = newTeam(1); // 1 人即满，leader 已占 1
        team.toForming();
        assertThrows(AppException.class, team::occupySeat);
    }

    @Test
    void memberRefundAfterSuccess_recordsFlag() {
        GroupTeam team = newTeam(1);
        team.toForming();
        team.memberPaid(); // SUCCESS
        team.memberRefundAfterSuccess();
        assertEquals(Integer.valueOf(1), team.getHasRefundAfterSuccess());
    }
}
