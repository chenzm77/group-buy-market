package com.github.chenzm77.auth.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 仅供 Gateway 内部使用，不允许最终透传给浏览器响应体 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthCredentialDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String sessionId;
    private String refreshTokenId;
    private Long sessionTtlSeconds;
    private Long refreshTokenTtlSeconds;
}
