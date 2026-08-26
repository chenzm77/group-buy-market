package com.github.chenzm77.auth.domain.acl;

import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;

public interface UserProfileProvider {

    UserPrincipal findByPhone(PhoneNumber phoneNumber);

    UserPrincipal findById(Long userId);

    UserPrincipal createByPhone(PhoneNumber phoneNumber);
}
