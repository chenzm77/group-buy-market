package com.github.chenzm77.fulfillment.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateFulfillmentCommandDTO implements Serializable {
    private Long orderId;
}
