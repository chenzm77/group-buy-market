package com.github.chenzm77.order.domain.strategy;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReserveResult {
    private Long teamId;
    private Long teamMemberId;
}
