package com.github.chenzm77.refund.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplyRefundCommandDTO implements Serializable {
    private Long orderId;
    // userId 由网关通过 RpcContext 透传，不在 DTO 中传递
    private String reason;
}
