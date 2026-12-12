package com.github.chenzm77.user.app.user;

import com.github.chenzm77.user.app.integration.outbound.event.UserBannedEvent;
import com.github.chenzm77.user.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.user.domain.user.service.IUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AccountBanTransaction {
    private final IUserService users;
    private final IntegrationMessagePublisher publisher;

    /** 禁用和待投递事件同时提交。当前只支持永久封禁，同一用户的重复请求共用一个事件。 */
    @Transactional
    public Long ban(String publicUserId) {
        Long userId = users.banUser(publicUserId);
        String key = userId.toString();
        publisher.publish("user.event.topic", "UserBanned", new UserBannedEvent(userId, System.currentTimeMillis()),
                key, key, key);
        return userId;
    }
}
