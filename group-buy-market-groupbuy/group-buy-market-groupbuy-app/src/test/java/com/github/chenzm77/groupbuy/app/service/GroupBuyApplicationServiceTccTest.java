package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.groupbuy.api.v1_0_0.dto.TryReserveGroupSeatRequestDTO;
import com.github.chenzm77.groupbuy.api.v1_0_0.dto.TryReserveGroupSeatResponseDTO;
import com.github.chenzm77.groupbuy.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.groupbuy.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.groupbuy.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.groupbuy.domain.activity.repository.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.domain.ranking.repository.TeamRankingRepository;
import com.github.chenzm77.groupbuy.domain.service.GroupBuyDomainService;
import com.github.chenzm77.groupbuy.domain.service.model.command.ConfirmResult;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveCommand;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * GroupBuyApplicationService 薄门面测试：验证 DTO→Command、Result→ResponseDTO 转换与集成消息发送。
 * TCC 跨聚合编排由 GroupBuyDomainServiceImplTest 守护，此处不重复验编排。
 */
class GroupBuyApplicationServiceTccTest {

    private final GroupBuyDomainService domainService = mock(GroupBuyDomainService.class);
    private final IntegrationMessagePublisher publisher = mock(IntegrationMessagePublisher.class);
    private final ActivityStatsRepository activityStats = mock(ActivityStatsRepository.class);
    private final TeamRankingRepository ranking = mock(TeamRankingRepository.class);
    private GroupBuyApplicationService service;

    @BeforeEach
    void setUp() {
        reset(domainService, publisher, activityStats, ranking);
        service = new GroupBuyApplicationService();
        ReflectionTestUtils.setField(service, "groupBuyDomainService", domainService);
        ReflectionTestUtils.setField(service, "integrationMessagePublisher", publisher);
        ReflectionTestUtils.setField(service, "activityStatsRepository", activityStats);
        ReflectionTestUtils.setField(service, "teamRankingRepository", ranking);
    }

    @Test
    void tryReserveConvertsDtoToCommandAndResultToResponse() {
        when(domainService.tryReserveGroupSeat(any(TryReserveCommand.class)))
                .thenReturn(TryReserveResult.builder().orderId(11L).teamId(41L)
                        .teamMemberId(51L).role(Constants.MemberRole.LEADER)
                        .status(Constants.ReservationStatus.TRIED).build());

        TryReserveGroupSeatResponseDTO result = service.tryReserveGroupSeat(openRequest());

        ArgumentCaptor<TryReserveCommand> captor = ArgumentCaptor.forClass(TryReserveCommand.class);
        verify(domainService).tryReserveGroupSeat(captor.capture());
        TryReserveCommand cmd = captor.getValue();
        assertEquals(11L, cmd.getOrderId());
        assertEquals(21L, cmd.getUserId());
        assertEquals(61L, cmd.getSpuId());
        assertEquals(71L, cmd.getActivityId());
        assertEquals(Constants.GroupAction.OPEN_TEAM, cmd.getGroupAction());
        assertEquals(3, cmd.getTargetCount());
        assertEquals(11L, result.getOrderId());
        assertEquals(41L, result.getTeamId());
        assertEquals(51L, result.getTeamMemberId());
        assertEquals(Constants.MemberRole.LEADER, result.getRole());
        assertEquals(Constants.ReservationStatus.TRIED, result.getStatus());
    }

    @Test
    void openConfirmUpdatesLocalProjectionsAndSchedulesDelayClose() {
        GroupTeam team = GroupTeam.builder().id(41L).activityId(71L).spuId(61L).leaderUserId(21L)
                .targetCount(3).lockedCount(1).status(Constants.TeamStatus.FORMING).build();
        TeamMember member = TeamMember.builder().id(51L).userId(21L).build();
        long expireAt = java.time.Instant.now().getEpochSecond() + 900;
        when(domainService.confirmOrderCreation(11L)).thenReturn(ConfirmResult.builder()
                .team(team).member(member).groupAction(Constants.GroupAction.OPEN_TEAM)
                .expireAtEpochSecond(expireAt).build());

        service.confirmOrderCreation(OrderCreationCommittedEventMessage.builder().orderId(11L).build());

        verify(activityStats).initIfAbsent(71L, 61L);
        verify(activityStats).increaseActiveTeam(71L);
        verify(activityStats).increaseJoinedMember(71L);
        verify(ranking).addTeam(71L, 41L, 3);
        verify(publisher, never()).publish(anyString(), anyString(), any(), any(), any(), any());
        verify(publisher).publishDelay(eq(Constants.MqTopic.GROUPBUY_COMMAND),
                eq(Constants.MqTag.CLOSE_EXPIRED_TEAM), any(), eq("41"),
                eq("CloseExpiredTeam:41"), eq("41"), anyLong());
    }

    @Test
    void joinConfirmUpdatesLocalStatsWithoutMqRoundTrip() {
        GroupTeam team = GroupTeam.builder().id(41L).activityId(71L).spuId(61L)
                .targetCount(3).lockedCount(2).status(Constants.TeamStatus.FORMING).build();
        TeamMember member = TeamMember.builder().id(51L).userId(22L).build();
        when(domainService.confirmOrderCreation(11L)).thenReturn(ConfirmResult.builder()
                .team(team).member(member).groupAction(Constants.GroupAction.JOIN_TEAM)
                .expireAtEpochSecond(null).build());

        service.confirmOrderCreation(OrderCreationCommittedEventMessage.builder().orderId(11L).build());

        verify(activityStats).increaseJoinedMember(71L);
        verifyNoInteractions(ranking, publisher);
    }

    @Test
    void duplicateConfirmIsNoOpAndPublishesNothing() {
        when(domainService.confirmOrderCreation(11L)).thenReturn(null);

        service.confirmOrderCreation(OrderCreationCommittedEventMessage.builder().orderId(11L).build());

        verifyNoInteractions(publisher, activityStats, ranking);
    }

    @Test
    void cancelDelegatesToDomainService() {
        service.cancelOrderCreation(OrderCreationAbortedEventMessage.builder().orderId(11L).build());
        verify(domainService).cancelOrderCreation(11L);
        verifyNoInteractions(publisher);
    }

    private TryReserveGroupSeatRequestDTO openRequest() {
        return TryReserveGroupSeatRequestDTO.builder().orderId(11L).userId(21L).spuId(61L)
                .activityId(71L).groupAction(Constants.GroupAction.OPEN_TEAM)
                .targetCount(3).expireSeconds(900L).build();
    }
}
