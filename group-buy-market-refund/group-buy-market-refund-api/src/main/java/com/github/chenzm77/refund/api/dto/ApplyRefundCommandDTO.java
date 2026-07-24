package com.github.chenzm77.refund.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplyRefundCommandDTO implements Serializable {
    private Long orderId;
    private Long userId;
    private String reason;
}
