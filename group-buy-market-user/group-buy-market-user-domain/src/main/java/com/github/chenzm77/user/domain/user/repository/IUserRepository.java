package com.github.chenzm77.user.domain.user.repository;

import com.github.chenzm77.user.domain.user.model.entity.UserEntity;

public interface IUserRepository {

    UserEntity queryUserById(Long userId);

    // 须在事务内调用；以用户记录协调同一用户的资料和地址写入，锁持续到事务结束。
    UserEntity queryUserByIdForUpdate(Long userId);

    UserEntity queryUserByPublicId(String publicUserId);

    UserEntity queryUserByPhone(String phone);

    boolean saveUser(UserEntity userEntity);

    boolean updateProfile(UserEntity userEntity);

    void banUser(Long userId);

    java.util.List<UserEntity> batchQueryUsers(java.util.List<Long> userIds);
}
