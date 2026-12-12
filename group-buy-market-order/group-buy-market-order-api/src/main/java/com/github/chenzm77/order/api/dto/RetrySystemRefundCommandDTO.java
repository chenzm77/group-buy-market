package com.github.chenzm77.order.api.dto;

import java.io.Serializable;
import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RetrySystemRefundCommandDTO implements Serializable {
    private Long orderId;
    private Long expectedVersion;
}
