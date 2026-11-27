package com.github.chenzm77.auth.infrastructure.adapter.acl;

import com.github.chenzm77.auth.app.acl.UserProfileProvider;
import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.user.api.IUserService;
import com.github.chenzm77.user.api.dto.UserResponseDTO;

import java.util.function.Supplier;

public class UserServiceProfileProvider implements UserProfileProvider {

    private final Supplier<IUserService> selectedUserService;

    public UserServiceProfileProvider(Supplier<IUserService> selectedUserService) {
        this.selectedUserService = selectedUserService;
    }

    @Override
    public UserPrincipal findOrCreateByPhone(PhoneNumber phoneNumber) {
        return toPrincipal(selectedUserService.get().createUserByPhone(phoneNumber.getValue()));
    }

    @Override
    public UserPrincipal findById(Long userId) {
        UserResponseDTO dto = selectedUserService.get().queryUserById(userId);
        if (dto == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        return toPrincipal(dto);
    }

    private UserPrincipal toPrincipal(UserResponseDTO dto) {
        if (dto == null) return null;
        return UserPrincipal.builder()
                .userId(dto.getId()).publicUserId(dto.getPublicUserId()).phone(dto.getPhone())
                .nickname(dto.getNickname()).avatar(dto.getAvatar())
                .role(dto.getRole()).banned(Integer.valueOf(0).equals(dto.getStatus()))
                .build();
    }
}
