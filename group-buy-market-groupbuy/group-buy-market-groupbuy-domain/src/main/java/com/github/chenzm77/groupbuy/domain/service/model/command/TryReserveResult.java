package com.github.chenzm77.groupbuy.domain.service.model.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 开团/参团 Try 领域结果。
 * Application 据此转换为 TryReserveGroupSeatResponseDTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TryReserveResult implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long teamId;
    private Long teamMemberId;
    /** LEADER / MEMBER */
    private String role;
    /** Reservation 状态：TRIED / CONFIRMED / CANCELLED */
    private String status;
}
