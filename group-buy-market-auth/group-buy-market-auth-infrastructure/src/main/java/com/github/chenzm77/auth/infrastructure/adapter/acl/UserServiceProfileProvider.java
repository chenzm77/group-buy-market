package com.github.chenzm77.auth.infrastructure.adapter.acl;

import com.github.chenzm77.auth.domain.acl.UserProfileProvider;
import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.auth.types.exception.AppException;
import com.github.chenzm77.user.api.IUserService;
import com.github.chenzm77.user.api.dto.UserResponseDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class UserServiceProfileProvider implements UserProfileProvider {

    @DubboReference(version = "1.0.0", check = false)
    private IUserService userService;

    @Override
    public UserPrincipal findByPhone(PhoneNumber phoneNumber) {
        return toPrincipal(userService.queryUserByPhone(phoneNumber.getValue()));
    }

    @Override
    public UserPrincipal findById(Long userId) {
        UserResponseDTO dto = userService.queryUserById(userId);
        if (dto == null) {
            throw new AppException(ResponseCode.USER_NOT_FOUND);
        }
        return toPrincipal(dto);
    }

    @Override
    public UserPrincipal createByPhone(PhoneNumber phoneNumber) {
        try {
            return toPrincipal(userService.createUserByPhone(phoneNumber.getValue()));
        } catch (Exception e) {
            log.warn("createByPhone failed, retry findByPhone, phone={}, error={}",
                    phoneNumber.getValue(), e.getMessage());
            UserPrincipal retry = findByPhone(phoneNumber);
            if (retry != null) return retry;
            throw new AppException(ResponseCode.SYSTEM_ERROR);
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
