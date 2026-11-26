package com.github.chenzm77.user.domain.user.acl;

/** 将已提交的账号封禁同步给 Auth。 */
public interface AccountBanSynchronizer {
    void synchronize(long userId);
}
