package com.github.chenzm77.groupbuy.domain.service.model.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 开团/参团 Try 领域命令（orderId 幂等键，不传 requestId）。
 * 一单一 SPU、一个团位；Domain Service 据此创建隐藏团或占用已有团位，并建立 PENDING_ORDER 成员。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TryReserveCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long userId;
    private Long spuId;
    private Long activityId;
    /** OPEN_TEAM / JOIN_TEAM */
    private String groupAction;
    /** 参团必填 */
    private Long targetTeamId;
    /** 开团必填，>=2 */
    private Integer targetCount;
    private Long expireSeconds;
}
