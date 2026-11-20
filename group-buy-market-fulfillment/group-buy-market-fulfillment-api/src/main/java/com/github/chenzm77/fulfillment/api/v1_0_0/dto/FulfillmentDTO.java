package com.github.chenzm77.fulfillment.api.v1_0_0.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FulfillmentDTO implements Serializable {
    private Long id;
    private Long orderId;
    private Long userId;
    private String addressSnapshot;
    private String status;
    private String logisticsCompany;
    private String logisticsNo;
    private Long shipTime;
    private Long receiveTime;
    private Long createTime;
    private Long updateTime;
}
