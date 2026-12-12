package com.github.chenzm77.auth.trigger.mq;

import com.github.chenzm77.auth.app.integration.inbound.event.UserBannedEventMessage;
import com.github.chenzm77.auth.app.session.AuthApplicationService;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = "user.event.topic", selectorExpression = "UserBanned",
        consumerGroup = "auth-user-banned-v1")
public class UserBannedEventConsumer implements RocketMQListener<UserBannedEventMessage> {
    private final AuthApplicationService auth;

    @Override
    public void onMessage(UserBannedEventMessage event) {
        // 与同步 RPC 共用幂等写入。失败直接抛出以触发消费重试。
        auth.recordAccountBan(event.getUserId());
    }
}
