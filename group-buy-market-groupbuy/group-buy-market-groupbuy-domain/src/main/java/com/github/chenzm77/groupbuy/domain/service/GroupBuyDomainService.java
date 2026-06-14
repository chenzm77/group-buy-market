package com.github.chenzm77.groupbuy.domain.service;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupResponseDTO;

public interface GroupBuyDomainService {

    /** 商品详情页拼团数据 */
    ShopDetailGroupResponseDTO serveForShopDetail(Long activityId);

    /** 占团位（开团/参团），返回 teamId + teamMemberId */
    TeamMember occupyTeamSeat(String requestId, Long userId, Long activityId, Long skuId,
                              String groupAction, Long teamId, Integer targetCount, Long expireSeconds);

    /** 订单创建后绑定 orderId */
    void bindOrder(Long teamMemberId, Long orderId);

    /** 支付成功后推进成员状态，成团则返回 team */
    GroupTeam memberPaid(Long teamMemberId);

    /** 取消团成员 */
    void cancelMember(Long teamMemberId);

    /** 退款团成员 */
    void refundMember(String refundId, Long teamMemberId);

    /** 关闭超时团，返回团下 orderId 列表供订单服务处理 */
    GroupTeam closeTimeoutTeam(Long teamId);
}
