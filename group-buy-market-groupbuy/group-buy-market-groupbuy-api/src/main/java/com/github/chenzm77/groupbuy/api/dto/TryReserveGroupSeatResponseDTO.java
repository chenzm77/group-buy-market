package com.github.chenzm77.groupbuy.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 拼团 TCC Try 响应（一单一个 TeamMember、一个团位） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TryReserveGroupSeatResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long teamId;
    private Long teamMemberId;
    /** LEADER / MEMBER */
    private String role;
    /** TRIED / CANCELLED */
    private String status;
    private Long teamExpireTime; // Unix 秒
}
