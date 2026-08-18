package com.github.chenzm77.groupbuy.domain.service.model;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** 一次真实发生的成员释放结果；Application 据此维护投影并写 Outbox。 */
@Getter
@AllArgsConstructor
public class MemberReleaseResult {
    private final GroupTeam team;
    private final TeamMember member;
    private final String previousStatus;
    private final String reason;
    private final boolean seatReleasedBeforeSuccess;
}
