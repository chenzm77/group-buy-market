package com.github.chenzm77.groupbuy.infrastructure.adapter.outbox;

import com.github.chenzm77.groupbuy.api.dto.CloseTimeoutTeamCommandDTO;
import com.github.chenzm77.groupbuy.domain.event.*;
import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import com.github.chenzm77.groupbuy.types.exception.AppException;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.Instant;

/** Groupbuy 的所有对外消息先写本地 Outbox；业务事务不再直接发送 RocketMQ。 */
@Component
public class OutboxDomainEventPublisher implements DomainEventPublisher {
    @Resource private OutboxWriter writer;

    @Override
    public void publish(BaseEvent event) {
        String tag = tagOf(event);
        String businessKey = teamIdOf(event);
        writer.publish(Constants.MqTopic.GROUPBUY_EVENT, tag, event, 2,
                businessKey, dedupKey(event, tag), null);
    }

    @Override
    public void publishCommand(String topic, String tag, Object payload) {
        writer.publish(topic, tag, payload, schemaVersion(tag), businessKey(payload), null, null);
    }

    @Override
    public void sendDelayCommand(String topic, String tag, Object payload, int delaySeconds) {
        String businessKey = businessKey(payload);
        writer.publish(topic, tag, payload, schemaVersion(tag), businessKey,
                tag + ":" + businessKey, Instant.now().getEpochSecond() + Math.max(0, delaySeconds));
    }

    private String tagOf(BaseEvent event) {
        if (event instanceof TeamCreatedEvent) return Constants.MqTag.TEAM_OPENED;
        if (event instanceof TeamJoinedEvent) return Constants.MqTag.TEAM_JOINED;
        if (event instanceof TeamMemberReleasedEvent) return Constants.MqTag.TEAM_MEMBER_RELEASED;
        if (event instanceof TeamSucceededEvent) return Constants.MqTag.TEAM_SUCCEEDED;
        if (event instanceof TeamClosedEvent) return Constants.MqTag.TEAM_CLOSED;
        throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(), "未配置消息映射 " + event.getClass());
    }

    private String teamIdOf(BaseEvent event) {
        if (event instanceof TeamCreatedEvent) return String.valueOf(((TeamCreatedEvent) event).getTeamId());
        if (event instanceof TeamJoinedEvent) return String.valueOf(((TeamJoinedEvent) event).getTeamId());
        if (event instanceof TeamMemberReleasedEvent) return String.valueOf(((TeamMemberReleasedEvent) event).getTeamId());
        if (event instanceof TeamSucceededEvent) return String.valueOf(((TeamSucceededEvent) event).getTeamId());
        if (event instanceof TeamClosedEvent) return String.valueOf(((TeamClosedEvent) event).getTeamId());
        return null;
    }

    private String dedupKey(BaseEvent event, String tag) {
        if (event instanceof TeamCreatedEvent || event instanceof TeamSucceededEvent
                || event instanceof TeamClosedEvent) {
            return tag + ":" + teamIdOf(event);
        }
        if (event instanceof TeamMemberReleasedEvent) {
            return tag + ":" + ((TeamMemberReleasedEvent) event).getTeamMemberId();
        }
        if (event instanceof TeamJoinedEvent) {
            return tag + ":" + ((TeamJoinedEvent) event).getTeamMemberId();
        }
        return tag + ":" + event.getEventId();
    }

    private String businessKey(Object payload) {
        return payload instanceof CloseTimeoutTeamCommandDTO
                ? String.valueOf(((CloseTimeoutTeamCommandDTO) payload).getTeamId()) : null;
    }

    private int schemaVersion(String tag) {
        return Constants.MqTag.CLOSE_EXPIRED_TEAM.equals(tag) ? 1 : 2;
    }
}
