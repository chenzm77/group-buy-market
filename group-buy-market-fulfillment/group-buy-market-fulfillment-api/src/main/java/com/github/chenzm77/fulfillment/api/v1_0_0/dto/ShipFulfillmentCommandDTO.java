package com.github.chenzm77.fulfillment.api.v1_0_0.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipFulfillmentCommandDTO implements Serializable {
    private Long orderId;
    private String logisticsCompany;
    private String logisticsNo;
}
