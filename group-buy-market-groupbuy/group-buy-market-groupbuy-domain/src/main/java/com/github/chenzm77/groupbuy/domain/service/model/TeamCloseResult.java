package com.github.chenzm77.groupbuy.domain.service.model;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

/** 一次真实发生的超时关团结果；重复关团返回 null，不重复产生外部事件。 */
@Getter
@AllArgsConstructor
public class TeamCloseResult {
    private final GroupTeam team;
    private final List<Long> cancelOrderIds;
    private final List<Long> refundOrderIds;
}
