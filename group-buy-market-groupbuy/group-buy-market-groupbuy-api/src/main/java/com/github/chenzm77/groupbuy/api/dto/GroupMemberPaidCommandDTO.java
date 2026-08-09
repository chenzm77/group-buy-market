package com.github.chenzm77.groupbuy.api.dto;

import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;
import java.io.Serializable;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class GroupMemberPaidCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;
    private Long teamMemberId;
    private Long orderId;
    /** v2.1：团 id */
    private Long teamId;
    /** v2.1：支付时间，epoch 毫秒 */
    private Long paidAt;
}
