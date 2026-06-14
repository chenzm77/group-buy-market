package com.github.chenzm77.groupbuy.api.dto;

import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;
import java.io.Serializable;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class OccupyTeamSeatCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;
    private String requestId;
    private Long userId;
    private Long activityId;
    private Long skuId;
    private String groupAction;   // OPEN_TEAM / JOIN_TEAM
    private Long teamId;          // JOIN_TEAM 时必填
    private Integer targetCount;  // OPEN_TEAM 时必填
    private Long expireSeconds;   // 团超时秒数
}
