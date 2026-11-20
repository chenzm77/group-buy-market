package com.github.chenzm77.refund.api.v1_0_0.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExecuteRefundCommandDTO implements Serializable {
    private Long refundId;
}
