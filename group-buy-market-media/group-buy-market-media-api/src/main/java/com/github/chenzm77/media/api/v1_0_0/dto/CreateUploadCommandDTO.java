package com.github.chenzm77.media.api.v1_0_0.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateUploadCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    @NotBlank
    private String fileName;
    @NotBlank
    private String contentType;
    @NotNull
    @Positive
    private Long size;
    @NotBlank
    private String usage;
}