package com.github.chenzm77.goods.domain.activity.model.vo;

/** 已启用的拼团排期，所有参与 SKU 均不可售时最低价为空。 */
public record ScheduledActivityPrice(Long activityId, Long startTime, Long endTime, Long minPrice) {}
