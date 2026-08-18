package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.groupbuy.api.dto.GroupMemberPaidCommandDTO;
import com.github.chenzm77.groupbuy.domain.event.DomainEventPublisher;
import com.github.chenzm77.groupbuy.domain.event.TeamClosedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamSucceededEvent;
import com.github.chenzm77.groupbuy.domain.ranking.repository.TeamRankingRepository;
import com.github.chenzm77.groupbuy.domain.service.GroupBuyDomainService;
import com.github.chenzm77.groupbuy.domain.service.model.TeamCloseResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 生命周期重复消息不得重复修改排行榜或重复写 Outbox。 */
class GroupBuyLifecycleApplicationServiceTest {

    private final GroupBuyDomainService domainService = mock(GroupBuyDomainService.class);
    private final TeamRepository teams = mock(TeamRepository.class);
    private final TeamRankingRepository ranking = mock(TeamRankingRepository.class);
    private final DomainEventPublisher publisher = mock(DomainEventPublisher.class);
    private GroupBuyApplicationService service;

    @BeforeEach
    void setUp() {
        reset(domainService, teams, ranking, publisher);
        service = new GroupBuyApplicationService();
        ReflectionTestUtils.setField(service, "groupBuyDomainService", domainService);
        ReflectionTestUtils.setField(service, "teamRepository", teams);
        ReflectionTestUtils.setField(service, "teamRankingRepository", ranking);
        ReflectionTestUtils.setField(service, "domainEventPublisher", publisher);
    }

    @Test
    void duplicateMemberPaidDoesNotRepeatProjectionOrEvent() {
        TeamMember member = TeamMember.builder().id(51L).orderId(11L).build();
        when(teams.findMemberByOrderId(11L)).thenReturn(member);
        when(domainService.memberPaid(51L)).thenReturn(null);

        service.memberPaid(GroupMemberPaidCommandDTO.builder().orderId(11L).build());

        verifyNoInteractions(ranking, publisher);
    }

    @Test
    void firstSuccessfulPaymentRemovesRankingAndPublishesOneEvent() {
        TeamMember member = TeamMember.builder().id(51L).orderId(11L).build();
        TeamMember teammate = TeamMember.builder().id(52L).orderId(12L).build();
        GroupTeam success = GroupTeam.builder().id(41L).activityId(71L).spuId(61L)
                .targetCount(2).lockedCount(2).paidCount(2).status(Constants.TeamStatus.SUCCESS)
                .members(Arrays.asList(member, teammate)).build();
        when(teams.findMemberByOrderId(11L)).thenReturn(member);
        when(domainService.memberPaid(51L)).thenReturn(success);

        service.memberPaid(GroupMemberPaidCommandDTO.builder().orderId(11L).build());

        verify(ranking).removeTeam(71L, 41L);
        verify(publisher).publish(any(TeamSucceededEvent.class));
    }

    @Test
    void duplicateTimeoutCloseDoesNotRepeatProjectionOrEvent() {
        when(domainService.findExpiredTeamIds(anyLong())).thenReturn(Collections.singletonList(41L));
        when(domainService.closeTimeoutTeam(41L)).thenReturn(null);

        service.scanExpiredTeams();

        verifyNoInteractions(ranking, publisher);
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
        verify(publisher).publish(any(TeamClosedEvent.class));
    }
}
