package com.github.chenzm77.goods.domain.product.acl;

import java.util.Map;

/**
 * ACL for querying group-buy activity statistics from the group-buy service.
 * v2.0 short-term: goods service acts as temporary proxy.
 * Long-term: Gateway/BFF aggregates goods + group-buy services.
 */
public interface GroupBuyActivityStatsProvider {

    /**
     * Query activity statistics for a given activity.
     *
     * @param activityId the activity id
     * @return stats map with keys: joinedCount, groupCount, successGroupCount, remainingSlots
     */
    Map<String, Object> queryActivityStats(Long activityId);
}
