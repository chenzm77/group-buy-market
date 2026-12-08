package com.github.chenzm77.goods.domain.activity.service;

import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;

public interface ActivityDomainService {

    Activity getCurrentActivity(Long spuId);

    Activity findByCreationRequestId(String requestId);

    void createActivity(Activity activity, int finalStatus);

    boolean finishInitialization(Long activityId, int status);

    void updateActivity(Activity activity);

    void deleteActivity(Long activityId);

    void createActivityItem(ActivityItem item, Long spuId);

    void updateActivityItem(ActivityItem item);

    void deleteActivityItem(Long activityId, Long skuId);
}
