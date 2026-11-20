package com.github.chenzm77.media.api.v1_0_0.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateDownloadUrlRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    @NotBlank
    private String assetId;
}