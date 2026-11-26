package com.github.chenzm77.user.domain.user.service;

import com.github.chenzm77.user.domain.user.model.entity.UserEntity;

import java.util.List;

public interface IUserService {

    UserEntity getProfile(Long userId);

    UserEntity queryUserById(Long userId);

    UserEntity queryUserByPublicId(String publicUserId);

    UserEntity queryUserByPhone(String phone);

    UserEntity createUserByPhone(String phone, String defaultAvatarUrl);

    void updateProfile(Long userId, String nickname, String avatar);

    Long banUser(String publicUserId);

    List<UserEntity> batchQueryUsers(List<Long> userIds);
}
