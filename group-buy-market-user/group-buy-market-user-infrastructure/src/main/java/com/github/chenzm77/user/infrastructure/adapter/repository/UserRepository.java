package com.github.chenzm77.user.infrastructure.adapter.repository;

import com.github.chenzm77.user.domain.user.repository.IUserRepository;
import com.github.chenzm77.user.domain.user.model.entity.UserEntity;
import com.github.chenzm77.user.infrastructure.dao.mapper.UserMapper;
import com.github.chenzm77.user.infrastructure.dao.po.User;
import com.github.chenzm77.user.infrastructure.util.segment.SegmentBizTag;
import com.github.chenzm77.user.infrastructure.util.segment.SegmentIdGenerator;
import com.github.chenzm77.user.types.common.Constants;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
public class UserRepository implements IUserRepository {

    @Resource
    private UserMapper userDao;

    @Resource
    private SegmentIdGenerator segmentIdGenerator;

    @Override
    public UserEntity queryUserById(Long userId) {
        User user = userDao.selectById(userId);
        return toEntity(user);
    }

    @Override
    public UserEntity queryUserByIdForUpdate(Long userId) {
        return toEntity(userDao.selectByIdForUpdate(userId));
    }

    @Override
    public UserEntity queryUserByPublicId(String publicUserId) {
        return toEntity(userDao.selectByPublicUserId(publicUserId));
    }

    @Override
    public UserEntity queryUserByPhone(String phone) {
        User user = userDao.selectByPhone(phone);
        return toEntity(user);
    }

    @Override
    public boolean saveUser(UserEntity userEntity) {
        if (userEntity.getId() == null) {
            userEntity.setId(segmentIdGenerator.nextId(SegmentBizTag.USER));
        }
        if (userEntity.getPublicUserId() == null) {
            userEntity.setPublicUserId(UUID.randomUUID().toString().replace("-", ""));
        }
        User user = new User();
        BeanUtils.copyProperties(userEntity, user);
        return userDao.insert(user) > 0;
    }

    @Override
    public boolean updateProfile(UserEntity userEntity) {
        User user = new User();
        BeanUtils.copyProperties(userEntity, user);
        return userDao.updateProfile(user) > 0;
    }

    @Override
    public void banUser(Long userId) {
        userDao.banUser(userId, Constants.UserStatus.BANNED);
    }

    @Override
    public List<UserEntity> batchQueryUsers(List<Long> userIds) {
        List<User> users = userDao.selectByIds(userIds);
        return users.stream().map(this::toEntity).collect(Collectors.toList());
    }

    private UserEntity toEntity(User user) {
        if (user == null) {
            return null;
        }
        UserEntity entity = new UserEntity();
        BeanUtils.copyProperties(user, entity);
        return entity;
    }
}
