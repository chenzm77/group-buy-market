package com.github.chenzm77.groupbuy.api.v1_0_0.dto;

import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;
import java.io.Serializable;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class CloseTimeoutTeamCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;
    private Long teamId;
    /** v2.1：期望到期时间，epoch 毫秒；消费端校验当前时间是否到期 */
    private Long expectedExpireAt;
}
