package com.github.chenzm77.user.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String publicUserId;
    private String phone;
    private String nickname;
    private String avatar;
    private String role;
    private Integer status;
}
