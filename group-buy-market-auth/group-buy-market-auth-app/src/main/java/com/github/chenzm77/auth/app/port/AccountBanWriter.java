package com.github.chenzm77.auth.app.port;

/** 写入网关鉴权所用的账号封禁标记。 */
public interface AccountBanWriter {
    void markBanned(long userId);
}
