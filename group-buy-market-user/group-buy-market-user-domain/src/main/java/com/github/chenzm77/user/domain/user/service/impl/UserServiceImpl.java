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
        log.debug("event=user.profile.queried userId={}", userId);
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
        log.debug("event=user.queried userId={}", userId);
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
        log.debug("event=user.queried_by_public_id userId={}", user.getId());
        return user;
    }

    @Override
    public UserEntity queryUserByPhone(String phone) {
        UserEntity user = userRepository.queryUserByPhone(phone);
        log.debug("event=user.queried_by_phone found={} userId={}",
                user != null, user == null ? null : user.getId());
        return user;
    }

    @Override
    public UserEntity createUserByPhone(String phone, String defaultAvatarUrl) {
        UserEntity exists = userRepository.queryUserByPhone(phone);
        if (exists != null) {
            log.debug("event=user.create.reused userId={}", exists.getId());
            return exists;
        }

        UserEntity user = new UserEntity();
        user.setPhone(phone);
        user.initNewUser(defaultAvatarUrl);

        try {
            boolean saved = userRepository.saveUser(user);
            if (saved) {
                log.info("event=user.created userId={}", user.getId());
            } else {
                log.warn("event=user.create.no_rows userId={}", user.getId());
                throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(),
                        ResponseCode.SYSTEM_ERROR.getInfo(), ResponseCode.SYSTEM_ERROR.getCategory());
            }
            return user;
        } catch (DuplicateKeyException e) {
            UserEntity retry = userRepository.queryUserByPhone(phone);
            if (retry != null) {
                // 并发创建已被正常收敛；数据库异常正文可能包含手机号，不写入日志。
                log.debug("event=user.create.concurrent_reused userId={}", retry.getId());
                return retry;
            }
            log.warn("event=user.create.conflict reason=duplicate_key_without_matching_user");
            throw new AppException(
                    ResponseCode.USER_ALREADY_EXISTS.getCode(),
                    ResponseCode.USER_ALREADY_EXISTS.getInfo(),
                    ResponseCode.USER_ALREADY_EXISTS.getCategory());
        }
    }

    @Override
    public void updateProfile(Long userId, String nickname, String avatar) {
        UserEntity user = userRepository.queryUserByIdForUpdate(userId);
        if (user == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        user.updateProfile(nickname, avatar);
        boolean updated = userRepository.updateProfile(user);
        if (updated) {
            log.info("event=user.profile.updated userId={}", userId);
        } else {
            log.warn("event=user.profile.update_no_rows userId={}", userId);
            throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(),
                    ResponseCode.SYSTEM_ERROR.getInfo(), ResponseCode.SYSTEM_ERROR.getCategory());
        }
    }

    @Override
    public Long banUser(String publicUserId) {
        if (publicUserId == null || publicUserId.isBlank() || publicUserId.length() > 32) {
            throw new AppException(ResponseCode.PARAM_ERROR.getCode(),
                    ResponseCode.PARAM_ERROR.getInfo(), ResponseCode.PARAM_ERROR.getCategory());
        }
        UserEntity user = queryUserByPublicId(publicUserId);
        if (!user.isBanned()) {
            userRepository.banUser(user.getId());
        }
        return user.getId();
    }

    @Override
    public List<UserEntity> batchQueryUsers(List<Long> userIds) {
        List<UserEntity> users = userRepository.batchQueryUsers(userIds);
        log.debug("event=user.batch_queried requestedCount={} returnedCount={}",
                userIds == null ? 0 : userIds.size(), users == null ? 0 : users.size());
        return users;
    }
}
