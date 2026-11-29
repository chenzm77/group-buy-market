package com.github.chenzm77.goods.app.acl;

import java.util.concurrent.CompletableFuture;

/** 商品详情使用的拼团统计与可参团队列。 */
public interface GroupBuyActivityStatsProvider {

    /**
     * Query group-buy shop detail for product detail page.
     * Returns stats + top waiting teams.
     *
     * @param activityId the activity id
     * @return GroupBuyShopDetail, or null if groupbuy service is unavailable
     */
    CompletableFuture<GroupBuyShopDetail> queryShopDetailAsync(Long activityId);
}
