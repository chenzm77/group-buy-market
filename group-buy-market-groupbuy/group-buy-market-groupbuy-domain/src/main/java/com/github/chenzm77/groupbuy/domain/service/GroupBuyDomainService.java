package com.github.chenzm77.groupbuy.domain.service;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupResponseDTO;

import java.util.List;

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

    /** 查询已到期的超时团（DB 扫描兜底） */
    List<Long> findExpiredTeamIds(long nowSeconds);

    /** 按 requestId 绑定订单（团长绑定推进 FORMING + 发 CloseExpiredTeam 延时） */
    void bindGroupOrder(String requestId, Long orderId);

    /** 撤销预留：原子取消成员 + 团 locked_count-1 + ZSet 修正；团长取消关闭 WAIT_LEADER_ORDER 团 */
    void cancelGroupReservation(String requestId, String reason);

    /** 查询预留状态 */
    TeamMember queryGroupReservation(String requestId);

    /** 查询 PENDING_ORDER 超时占位成员 ID（幽灵占位短超时扫描） */
    List<Long> findExpiredPendingOrderMemberIds(long deadlineSeconds);

    /** 按成员 ID 查询 */
    TeamMember findMemberById(Long memberId);
}
