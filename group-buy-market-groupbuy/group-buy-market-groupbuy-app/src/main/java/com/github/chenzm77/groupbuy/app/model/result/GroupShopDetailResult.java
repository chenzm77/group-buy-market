package com.github.chenzm77.groupbuy.app.model.result;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 商品页拼团查询用例的组合结果：统计读模型与候选团，不承担 RPC 序列化契约。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupShopDetailResult {
    private Long activityId;
    private Long spuId;
    private Integer successTeamCount;
    private Integer successMemberCount;
    private Integer activeTeamCount;
    private Integer joinedMemberCount;
    private List<GroupTeam> topWaitingTeams;
}

