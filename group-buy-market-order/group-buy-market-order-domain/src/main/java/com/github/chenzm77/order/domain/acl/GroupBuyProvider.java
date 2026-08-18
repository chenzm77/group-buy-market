package com.github.chenzm77.order.domain.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 拼团服务防腐层 */
public interface GroupBuyProvider {

    /** TCC Try：按 orderId 占团位（一单一个 TeamMember/一个团位）；返回 team/member IDs */
    GroupTryResult tryReserveGroupSeat(Long orderId, Long userId, Long spuId, Long activityId,
                                       String groupAction, Long targetTeamId, Integer targetCount, Long expireSeconds);

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    class GroupTryResult {
        private Long orderId;
        private Long teamId;
        private Long teamMemberId;
        private String role;
        private String status;
    }
}
