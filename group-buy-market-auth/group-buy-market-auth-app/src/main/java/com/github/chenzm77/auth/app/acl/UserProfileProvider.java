package com.github.chenzm77.auth.app.acl;

import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;

public interface UserProfileProvider {

    UserPrincipal findOrCreateByPhone(PhoneNumber phoneNumber);

    UserPrincipal findById(Long userId);
}
