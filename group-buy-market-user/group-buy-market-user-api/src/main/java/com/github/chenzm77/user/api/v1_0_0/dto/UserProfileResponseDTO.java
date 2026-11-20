package com.github.chenzm77.user.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 当前用户对外资料；只提供公开用户标识，不包含内部用户主键。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserProfileResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String publicUserId;
    private String phone;
    private String nickname;
    private String avatar;
    private String role;
    private Integer status;
}
