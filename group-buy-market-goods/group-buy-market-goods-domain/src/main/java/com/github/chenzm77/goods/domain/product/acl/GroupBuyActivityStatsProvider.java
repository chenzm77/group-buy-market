package com.github.chenzm77.goods.domain.product.acl;

import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;

/**
 * ACL for querying group-buy detail data from the group-buy service.
 * v2.0 short-term: goods service acts as temporary proxy.
 * Long-term: Gateway/BFF aggregates goods + group-buy services.
 */
public interface GroupBuyActivityStatsProvider {

    /**
     * Query group-buy shop detail for product detail page.
     * Returns stats + top waiting teams.
     *
     * @param activityId the activity id
     * @return GroupBuyShopDetail, or null if groupbuy service is unavailable
     */
    GroupBuyShopDetail queryShopDetail(Long activityId);
}
