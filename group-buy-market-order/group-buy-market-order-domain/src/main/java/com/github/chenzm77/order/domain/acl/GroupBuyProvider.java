package com.github.chenzm77.order.domain.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 拼团服务防腐层 */
public interface GroupBuyProvider {

    OccupyResult occupyTeamSeat(String requestId, Long userId, Long activityId, Long skuId,
                                String groupAction, Long teamId, Integer targetCount, Long expireSeconds);

    void bindOrder(Long teamMemberId, Long orderId);

    /** v2.1：按 requestId 绑定订单 */
    void bindGroupOrder(String requestId, Long orderId);

    /** v2.1：撤销团位预留 */
    void cancelGroupReservation(String requestId, String reason);

    void memberPaid(Long teamMemberId);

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
