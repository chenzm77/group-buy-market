package com.github.chenzm77.auth.domain.model.aggregate;

import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefreshToken implements Serializable {
    private static final long serialVersionUID = 1L;

    private String refreshTokenId;
    private Long userId;
    private Long issuedAt;

    public static RefreshToken issue(Long userId) {
        if (userId == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        return RefreshToken.builder()
                .refreshTokenId(UUID.randomUUID().toString())
                .userId(userId)
                .issuedAt(Instant.now().getEpochSecond())
                .build();
    }
}
