package com.github.chenzm77.order.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RefundOrderSnapshotDTO implements Serializable {
    private Long orderId;
    private Long userId;
    private Long payableAmount;
    private String status;
}
