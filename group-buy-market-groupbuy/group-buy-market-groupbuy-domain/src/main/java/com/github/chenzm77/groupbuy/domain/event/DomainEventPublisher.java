package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;

public interface DomainEventPublisher {

    void publish(BaseEvent event);

    /** 发送跨服务命令到 topic:tag，消费者按精确 Tag 订阅 */
    void publishCommand(String topic, String tag, Object payload);

    /** 发送延时命令到 topic:tag */
    void sendDelayCommand(String topic, String tag, Object payload, int delaySeconds);
}
