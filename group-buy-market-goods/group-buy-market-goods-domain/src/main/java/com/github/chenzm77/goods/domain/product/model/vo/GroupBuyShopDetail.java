package com.github.chenzm77.goods.domain.product.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * 拼团商品详情聚合数据（来自 groupbuy-service 的防腐层返回对象）。
 * goods-domain 不依赖 groupbuy-api DTO，由 infrastructure 层负责转换。
 */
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
