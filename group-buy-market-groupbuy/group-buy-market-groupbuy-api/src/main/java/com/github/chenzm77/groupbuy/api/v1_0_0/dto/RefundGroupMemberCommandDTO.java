package com.github.chenzm77.groupbuy.api.v1_0_0.dto;

import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;
import java.io.Serializable;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class RefundGroupMemberCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;
    private String refundId;
    private Long orderId;
    private String reason;
}
