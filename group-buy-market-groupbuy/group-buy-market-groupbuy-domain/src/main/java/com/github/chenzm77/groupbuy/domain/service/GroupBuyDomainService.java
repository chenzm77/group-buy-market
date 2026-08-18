package com.github.chenzm77.groupbuy.domain.service;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.service.model.MemberReleaseResult;
import com.github.chenzm77.groupbuy.domain.service.model.TeamCloseResult;

import java.util.List;

public interface GroupBuyDomainService {

    /** 支付成功后推进成员状态；重复消息返回 null。 */
    GroupTeam memberPaid(Long teamMemberId);

    /** 取消团成员；重复消息返回 null。 */
    MemberReleaseResult cancelMember(Long teamMemberId);

    /** 退款团成员；重复消息返回 null。 */
    MemberReleaseResult refundMember(String refundId, Long teamMemberId);

    /** 关闭超时团；只有首次 FORMING→FAILED_TIMEOUT 返回结果。 */
    TeamCloseResult closeTimeoutTeam(Long teamId);

    /** 查询已到期的超时团（DB 扫描兜底） */
    List<Long> findExpiredTeamIds(long nowSeconds);

}
