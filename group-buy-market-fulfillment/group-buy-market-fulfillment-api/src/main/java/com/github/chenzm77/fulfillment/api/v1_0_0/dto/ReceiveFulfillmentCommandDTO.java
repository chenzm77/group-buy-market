package com.github.chenzm77.fulfillment.api.v1_0_0.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReceiveFulfillmentCommandDTO implements Serializable {
    private Long orderId;
}
