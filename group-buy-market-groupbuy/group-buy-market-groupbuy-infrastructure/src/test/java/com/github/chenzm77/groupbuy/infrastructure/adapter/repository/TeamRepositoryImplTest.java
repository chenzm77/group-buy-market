package com.github.chenzm77.groupbuy.infrastructure.adapter.repository;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.TeamMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.TeamMemberMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupTeamPO;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.TeamMemberPO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class TeamRepositoryImplTest {
    @Test
    void generatedIdsAreReturnedToTeamAndMember() {
        TeamMapper teamMapper = mock(TeamMapper.class);
        TeamMemberMapper memberMapper = mock(TeamMemberMapper.class);
        TeamRepositoryImpl repository = new TeamRepositoryImpl();
        ReflectionTestUtils.setField(repository, "teamMapper", teamMapper);
        ReflectionTestUtils.setField(repository, "memberMapper", memberMapper);
        doAnswer(call -> { call.<GroupTeamPO>getArgument(0).setId(101L); return null; })
                .when(teamMapper).insert(any(GroupTeamPO.class));
        doAnswer(call -> { call.<TeamMemberPO>getArgument(0).setId(201L); return null; })
                .when(memberMapper).insert(any(TeamMemberPO.class));

        GroupTeam team = GroupTeam.builder().activityId(1L).spuId(2L).leaderUserId(3L).targetCount(3).build();
        team.open(900L);
        repository.save(team);
        TeamMember member = TeamMember.builder().teamId(team.getId()).activityId(1L).userId(3L).orderId(4L).build();
        member.init("LEADER");
        repository.saveMember(member);

        assertEquals(101L, team.getId());
        assertEquals(201L, member.getId());
    }
}
