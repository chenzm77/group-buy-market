package com.github.chenzm77.goods.domain.activity.model.aggregate;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Activity implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final int INITIALIZING = 2;

    private Long id;
    private String creationRequestId;
    private String creationFingerprint;
    private Long spuId;
    private String name;
    private Long startTime;
    private Long endTime;
    private Integer groupSize;
    private Integer status;
    private Long createTime;
    private List<ActivityItem> items;

    public void configure(String name, Long startTime, Long endTime, Integer groupSize) {
        if (name == null || name.isBlank() || name.length() > 255) {
            throw invalidConfiguration("活动名称不能为空且最多 255 个字符");
        }
        requireValidWindow(startTime, endTime);
        if (groupSize == null || groupSize < 2) {
            throw invalidConfiguration("拼团活动至少两人成团");
        }
        this.name = name;
        this.startTime = startTime;
        this.endTime = endTime;
        this.groupSize = groupSize;
    }

    public static void requireValidWindow(Long startTime, Long endTime) {
        if (startTime == null || startTime <= 0 || endTime == null || endTime <= startTime) {
            throw invalidConfiguration("活动结束时间必须晚于开始时间，开始时间必须为正数");
        }
    }

    private static AppException invalidConfiguration(String message) {
        return new AppException(ResponseCode.INVALID_PARAMETER.getCode(), message,
                ResponseCode.INVALID_PARAMETER.getCategory());
    }

    public void create() {
        this.createTime = Instant.now().getEpochSecond();
        this.status = status == null ? 0 : status;
    }

    public boolean isInitializing() {
        return Integer.valueOf(INITIALIZING).equals(status);
    }

    public void enable() {
        this.status = 1;
    }

    public void disable() {
        this.status = 0;
    }

    public boolean isEffectiveNow() {
        long now = Instant.now().getEpochSecond();
        return status != null && status == 1
                && startTime != null && startTime <= now
                && endTime != null && endTime >= now;
    }
}
