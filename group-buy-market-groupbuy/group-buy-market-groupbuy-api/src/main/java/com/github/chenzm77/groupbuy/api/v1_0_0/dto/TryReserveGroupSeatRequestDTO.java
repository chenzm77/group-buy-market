package com.github.chenzm77.groupbuy.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 拼团 TCC Try（orderId 幂等；不传 SKU 或 items，活动属于 SPU） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TryReserveGroupSeatRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long userId;
    private Long spuId;
    private Long activityId;
    /** OPEN_TEAM / JOIN_TEAM */
    private String groupAction;
    /** JOIN_TEAM 必填，OPEN_TEAM 为空 */
    private Long targetTeamId;
    /** OPEN_TEAM 的成团人数 */
    private Integer targetCount;
    private Long expireSeconds;
}
