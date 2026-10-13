package com.github.chenzm77.user.domain.user.service.impl;

import com.github.chenzm77.user.domain.user.repository.IUserRepository;
import com.github.chenzm77.user.domain.user.model.entity.UserEntity;
import com.github.chenzm77.user.domain.user.service.IUserService;
import com.github.chenzm77.user.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.List;

@Slf4j
@Service
public class UserServiceImpl implements IUserService {

    @Resource
    private IUserRepository userRepository;

    @Override
    public UserEntity getProfile(Long userId) {
        UserEntity user = userRepository.queryUserById(userId);
        if (user == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        if (user.isBanned()) {
            throw new AppException(
                    ResponseCode.USER_BANNED.getCode(),
                    ResponseCode.USER_BANNED.getInfo(),
                    ResponseCode.USER_BANNED.getCategory());
        }
        return user;
    }

    @Override
    public UserEntity queryUserById(Long userId) {
        UserEntity user = userRepository.queryUserById(userId);
        if (user == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        return user;
    }

    @Override
    public UserEntity queryUserByPublicId(String publicUserId) {
        UserEntity user = userRepository.queryUserByPublicId(publicUserId);
        if (user == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        return user;
    }

    @Override
    public UserEntity queryUserByPhone(String phone) {
        return userRepository.queryUserByPhone(phone);
    }

    @Override
    public UserEntity createUserByPhone(String phone, String defaultAvatarUrl) {
        UserEntity exists = userRepository.queryUserByPhone(phone);
        if (exists != null) {
            return exists;
        }

        UserEntity user = new UserEntity();
        user.setPhone(phone);
        user.initNewUser(defaultAvatarUrl);

        try {
            userRepository.saveUser(user);
            return user;
        } catch (DuplicateKeyException e) {
            log.warn("createUserByPhone duplicate key for phone={}, retry query", phone, e);
            UserEntity retry = userRepository.queryUserByPhone(phone);
            if (retry != null) {
                return retry;
            }
            throw new AppException(
                    ResponseCode.USER_ALREADY_EXISTS.getCode(),
                    ResponseCode.USER_ALREADY_EXISTS.getInfo(),
                    ResponseCode.USER_ALREADY_EXISTS.getCategory());
        }
    }

    @Override
    public void updateProfile(Long userId, String nickname, String avatar) {
        UserEntity user = userRepository.queryUserById(userId);
        if (user == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        user.updateProfile(nickname, avatar);
        userRepository.updateUser(user);
    }

    @Override
    public List<UserEntity> batchQueryUsers(List<Long> userIds) {
        return userRepository.batchQueryUsers(userIds);
    }
}
