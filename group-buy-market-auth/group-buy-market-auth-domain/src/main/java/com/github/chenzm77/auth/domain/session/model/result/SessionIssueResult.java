package com.github.chenzm77.auth.domain.session.model.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** domain 返回给 app 的领域结果对象 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SessionIssueResult {

    private Long userId;
    private String phone;
    private String nickname;
    private String avatar;
    private String role;

    private String sessionId;
    private String refreshTokenId;

    private Long sessionTtlSeconds;
    private Long refreshTokenTtlSeconds;
}
