package com.github.chenzm77.auth.infrastructure.adapter.acl;

import com.github.chenzm77.auth.domain.acl.UserProfileProvider;
import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.user.api.v1_0_0.IUserService;
import com.github.chenzm77.user.api.v1_0_0.dto.UserResponseDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class UserServiceProfileProvider implements UserProfileProvider {

    @DubboReference(version = IUserService.VERSION, check = false)
    private IUserService userService;

    @Override
    public UserPrincipal findByPhone(PhoneNumber phoneNumber) {
        return toPrincipal(userService.queryUserByPhone(phoneNumber.getValue()));
    }

    @Override
    public UserPrincipal findById(Long userId) {
        UserResponseDTO dto = userService.queryUserById(userId);
        if (dto == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        return toPrincipal(dto);
    }

    @Override
    public UserPrincipal createByPhone(PhoneNumber phoneNumber) {
        try {
            return toPrincipal(userService.createUserByPhone(phoneNumber.getValue()));
        } catch (Exception e) {
            log.warn("event=auth.user_creation.retry_lookup exceptionType={}", e.getClass().getSimpleName());
            UserPrincipal retry = findByPhone(phoneNumber);
            if (retry != null) return retry;
            throw new AppException(
                    ResponseCode.SYSTEM_ERROR.getCode(),
                    ResponseCode.SYSTEM_ERROR.getInfo(),
                    ResponseCode.SYSTEM_ERROR.getCategory());
        }
    }

    private UserPrincipal toPrincipal(UserResponseDTO dto) {
        if (dto == null) return null;
        return UserPrincipal.builder()
                .userId(dto.getId()).publicUserId(dto.getPublicUserId()).phone(dto.getPhone())
                .nickname(dto.getNickname()).avatar(dto.getAvatar())
                .role(dto.getRole()).status(dto.getStatus())
                .build();
    }
}
