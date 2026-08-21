package com.github.chenzm77.groupbuy.domain.service;

import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.domain.service.model.MemberReleaseResult;
import com.github.chenzm77.groupbuy.domain.service.model.TeamCloseResult;
import com.github.chenzm77.groupbuy.domain.service.model.command.ConfirmResult;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveCommand;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;

import java.util.List;
import java.util.Map;

/**
 * Groupbuy 限界上下文跨聚合领域服务。
 * 编排 GroupOrderReservation + GroupTeam + TeamMember 三聚合的本地业务：
 * 创建订单 TCC 的 Try/Confirm/Cancel，以及支付/取消/退款/超时关团。
 * Groupbuy 只是 TCC 资源参与者，不重新设计 TCC，不注入消息发布器。
 * Application 据本服务返回的 Result 维护读模型并写对外集成消息 Outbox。
 */
public interface GroupBuyDomainService {

    // ===== 创建订单 TCC 分支（orderId 是参与者唯一业务键） =====

    /** 开团/参团 Try：校验、归一化、fingerprint、隐藏团或占位、PENDING_ORDER 成员、Reservation 绑定。幂等返回已有结果。 */
    TryReserveResult tryReserveGroupSeat(TryReserveCommand command);

    /** 创建 Confirm：RESERVED -> CONFIRMED；成员 PENDING_ORDER -> WAIT_PAY；开团则隐藏团 FORMING 并算出 expireAt。重复 Confirm 返回 null。 */
    ConfirmResult confirmOrderCreation(Long orderId);

    /** 创建 Cancel：无记录插墓碑；RESERVED 释放团位或关隐藏团、成员取消、Reservation CANCELLED。幂等。 */
    void cancelOrderCreation(Long orderId);

    // ===== 团生命周期 =====

    /** 支付成功后推进成员状态；重复消息返回 null。 */
    GroupTeam memberPaid(Long teamMemberId);

    /** 取消团成员；重复消息返回 null。 */
    MemberReleaseResult cancelMember(Long teamMemberId);

    /** 退款团成员；重复消息返回 null。 */
    MemberReleaseResult refundMember(String refundId, Long teamMemberId);

    /** 关闭超时团；只有首次 FORMING -> FAILED_TIMEOUT 返回结果。 */
    TeamCloseResult closeTimeoutTeam(Long teamId);

    /** 查询已到期的超时团（DB 扫描兜底） */
    List<Long> findExpiredTeamIds(long nowSeconds);

    // ===== 对账与查询（供 Application 编排，避免 App 直接操作仓储） =====

    /** 对账扫描：长期 TRIED 的 Reservation。 */
    List<GroupOrderReservation> findTriedReservations(long beforeSeconds, int limit);

    /** 按 orderId 查 Reservation（只读，RPC 查询用）。 */
    GroupOrderReservation findReservationByOrderId(Long orderId);

    /** 按 orderId 解析绑定的团成员（生命周期命令入参解析用）；找不到返回 null。 */
    com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember findMemberByOrderId(Long orderId);

    /** 按 teamId 列表批量查团（商品详情页 Top 团用）。 */
    List<GroupTeam> findTeamsByIds(List<Long> teamIds);

    /** 活动成团统计降级源（successTeamCount / successPeopleCount）。 */
    Map<String, Object> getActivityGroupStats(Long activityId);
}
