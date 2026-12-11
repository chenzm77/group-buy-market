package com.github.chenzm77.refund.api.dto;

import lombok.*;
import java.io.Serializable;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class ShipRefundGoodsCommandDTO implements Serializable {
    private Long refundId;
    private Long version;
    private String refundNo;
    private String returnLogisticsCompany;
    private String returnLogisticsNo;
}
