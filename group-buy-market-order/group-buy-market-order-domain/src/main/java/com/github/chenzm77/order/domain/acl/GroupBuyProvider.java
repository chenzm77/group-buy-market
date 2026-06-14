package com.github.chenzm77.order.domain.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 拼团服务防腐层 */
public interface GroupBuyProvider {

    /** 占团位，返回 {teamId, teamMemberId, role} */
    OccupyResult occupyTeamSeat(String requestId, Long userId, Long activityId, Long skuId,
                                String groupAction, Long teamId, Integer targetCount, Long expireSeconds);

    /** 订单创建后绑定 */
    void bindOrder(Long teamMemberId, Long orderId);

    /** 取消团成员 */
    void cancelMember(Long teamMemberId);

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class OccupyResult {
        private Long teamId;
        private Long teamMemberId;
        private String role;
    }
}
