package com.github.chenzm77.payment.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreatePaymentCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    // userId 由网关通过 RpcContext 透传，不在 DTO 中传递
    private String channel;
}
