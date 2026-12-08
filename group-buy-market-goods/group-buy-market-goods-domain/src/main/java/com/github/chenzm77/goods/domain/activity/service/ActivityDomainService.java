package com.github.chenzm77.goods.domain.activity.service;

import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.domain.activity.model.vo.ScheduledActivityPrice;

import java.util.List;

public interface ActivityDomainService {

    Activity getCurrentActivity(Long spuId);

    List<ScheduledActivityPrice> getScheduledPrices(Long spuId);

    Activity findByCreationRequestId(String requestId);

    void createActivity(Activity activity, int finalStatus);

    boolean finishInitialization(Long activityId, int status);

    void updateActivity(Activity activity);

    Long deleteActivity(Long activityId);

    void createActivityItem(ActivityItem item, Long spuId);

    Long updateActivityItem(ActivityItem item);

    Long deleteActivityItem(Long activityId, Long skuId);
}
