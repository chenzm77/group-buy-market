package com.github.chenzm77.media.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DownloadUrlDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String assetId;
    private String downloadUrl;
    private Long expiresAt;
}