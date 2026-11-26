package com.github.chenzm77.user.infrastructure.dao.mapper;

import com.github.chenzm77.user.infrastructure.dao.po.User;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface UserMapper {

    User selectById(Long id);

    User selectByIdForUpdate(Long id);

    User selectByPublicUserId(String publicUserId);

    User selectByPhone(String phone);

    int insert(User user);

    int updateProfile(User user);

    int banUser(@Param("userId") Long userId, @Param("bannedStatus") int bannedStatus);

    List<User> selectByIds(@Param("ids") List<Long> ids);
}
