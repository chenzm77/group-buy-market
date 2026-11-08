package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.groupbuy.app.integration.inbound.command.MarkGroupMemberPaidCommandMessage;
import com.github.chenzm77.groupbuy.app.integration.outbound.event.TeamClosedEvent;
import com.github.chenzm77.groupbuy.app.integration.outbound.event.TeamSucceededEvent;
import com.github.chenzm77.groupbuy.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.groupbuy.domain.activity.repository.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.domain.ranking.repository.TeamRankingRepository;
import com.github.chenzm77.groupbuy.domain.service.GroupBuyDomainService;
import com.github.chenzm77.groupbuy.domain.service.model.TeamCloseResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.types.common.Constants;
import java.util.Arrays;
import java.util.Collections;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** 生命周期重复消息不得重复修改排行榜或重复写 Outbox。 */
class GroupBuyLifecycleApplicationServiceTest {

    private final GroupBuyDomainService domainService = mock(GroupBuyDomainService.class);
    private final TeamRankingRepository ranking = mock(TeamRankingRepository.class);
    private final ActivityStatsRepository activityStats = mock(ActivityStatsRepository.class);
    private final IntegrationMessagePublisher publisher = mock(IntegrationMessagePublisher.class);
    private GroupBuyApplicationService service;

    @BeforeEach
    void setUp() {
        reset(domainService, ranking, activityStats, publisher);
        service = new GroupBuyApplicationService();
        ReflectionTestUtils.setField(service, "groupBuyDomainService", domainService);
        ReflectionTestUtils.setField(service, "teamRankingRepository", ranking);
        ReflectionTestUtils.setField(service, "activityStatsRepository", activityStats);
        ReflectionTestUtils.setField(service, "integrationMessagePublisher", publisher);
    }

    @Test
    void duplicateMemberPaidDoesNotRepeatProjectionOrEvent() {
        TeamMember member = TeamMember.builder().id(51L).orderId(11L).build();
        when(domainService.findMemberByOrderId(11L)).thenReturn(member);
        when(domainService.memberPaid(51L)).thenReturn(null);

        service.memberPaid(MarkGroupMemberPaidCommandMessage.builder().orderId(11L).build());

        verifyNoInteractions(ranking, activityStats, publisher);
    }

    @Test
    void firstSuccessfulPaymentRemovesRankingAndPublishesOneEvent() {
        TeamMember member = TeamMember.builder().id(51L).orderId(11L).build();
        TeamMember teammate = TeamMember.builder().id(52L).orderId(12L).build();
        GroupTeam success = GroupTeam.builder().id(41L).activityId(71L).spuId(61L)
                .targetCount(2).lockedCount(2).paidCount(2).status(Constants.TeamStatus.SUCCESS)
                .members(Arrays.asList(member, teammate)).build();
        when(domainService.findMemberByOrderId(11L)).thenReturn(member);
        when(domainService.memberPaid(51L)).thenReturn(success);

        service.memberPaid(MarkGroupMemberPaidCommandMessage.builder().orderId(11L).build());

        verify(ranking).removeTeam(71L, 41L);
        verify(activityStats).markTeamSuccess(71L, 2);
        verify(publisher).publish(anyString(), anyString(), any(TeamSucceededEvent.class),
                any(), any(), any());
    }

    @Test
    void duplicateTimeoutCloseDoesNotRepeatProjectionOrEvent() {
        when(domainService.findExpiredTeamIds(anyLong())).thenReturn(Collections.singletonList(41L));
        when(domainService.closeTimeoutTeam(41L)).thenReturn(null);

        service.scanExpiredTeams();

        verifyNoInteractions(ranking, activityStats, publisher);
    }

    @Test
    void firstTimeoutClosePublishesExactlyOnce() {
        GroupTeam closed = GroupTeam.builder().id(41L).activityId(71L).spuId(61L)
                .targetCount(3).lockedCount(2).paidCount(1)
                .status(Constants.TeamStatus.FAILED_TIMEOUT).build();
        when(domainService.findExpiredTeamIds(anyLong())).thenReturn(Collections.singletonList(41L));
        when(domainService.closeTimeoutTeam(41L)).thenReturn(
                new TeamCloseResult(closed, Collections.singletonList(11L), Collections.singletonList(12L)));

        service.scanExpiredTeams();

        verify(ranking).removeTeam(71L, 41L);
        verify(activityStats).decreaseActiveTeam(71L);
        verify(publisher).publish(anyString(), anyString(), any(TeamClosedEvent.class),
                any(), any(), any());
    }
}
