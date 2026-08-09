package com.github.chenzm77.groupbuy.api.dto;

import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;
import java.io.Serializable;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class CancelGroupMemberCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;
    private Long teamMemberId;
    /** v2.1：订单 id */
    private Long orderId;
    /** v2.1：团 id */
    private Long teamId;
    /** v2.1：取消原因 */
    private String reason;
}
