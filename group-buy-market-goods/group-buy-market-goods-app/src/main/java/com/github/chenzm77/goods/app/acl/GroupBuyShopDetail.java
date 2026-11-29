package com.github.chenzm77.goods.app.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/** 商品详情需要的拼团统计与可参团列表。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupBuyShopDetail implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long activityId;
    private Long spuId;
    private Integer successTeamCount;
    private Integer activeTeamCount;
    private Integer successMemberCount;
    private Integer joinedMemberCount;
    private List<GroupBuyTeamBrief> topWaitingTeams;
}
