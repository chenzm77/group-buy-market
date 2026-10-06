package com.github.chenzm77.groupbuy.infrastructure.adapter.repository;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.TeamMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.TeamMemberMapper;
import com.github.chenzm77.groupbuy.infrastructure.util.segment.SegmentBizTag;
import com.github.chenzm77.groupbuy.infrastructure.util.segment.SegmentIdGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TeamRepositoryImplTest {
    @Test
    void generatedIdsAreReturnedToTeamAndMember() {
        TeamMapper teamMapper = mock(TeamMapper.class);
        TeamMemberMapper memberMapper = mock(TeamMemberMapper.class);
        SegmentIdGenerator segmentIdGenerator = mock(SegmentIdGenerator.class);
        TeamRepositoryImpl repository = new TeamRepositoryImpl();
        ReflectionTestUtils.setField(repository, "teamMapper", teamMapper);
        ReflectionTestUtils.setField(repository, "memberMapper", memberMapper);
        ReflectionTestUtils.setField(repository, "segmentIdGenerator", segmentIdGenerator);
        when(segmentIdGenerator.nextId(SegmentBizTag.TEAM)).thenReturn(101L);
        when(segmentIdGenerator.nextId(SegmentBizTag.TEAM_MEMBER)).thenReturn(201L);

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
