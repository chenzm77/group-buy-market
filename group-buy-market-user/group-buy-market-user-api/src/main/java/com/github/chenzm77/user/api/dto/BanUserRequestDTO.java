package com.github.chenzm77.user.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BanUserRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    @NotBlank
    @Size(max = 32)
    private String publicUserId;
}
