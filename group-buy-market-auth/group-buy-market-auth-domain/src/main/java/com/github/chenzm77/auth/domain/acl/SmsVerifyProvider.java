package com.github.chenzm77.auth.domain.acl;

import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;

public interface SmsVerifyProvider {

    void sendVerifyCode(PhoneNumber phoneNumber);

    boolean checkVerifyCode(PhoneNumber phoneNumber, String code);
}
