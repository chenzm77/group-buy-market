package com.github.chenzm77.goods.app.acl;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** 查询用户在当前商品下可用的优惠券。 */
public interface MarketingCouponProvider {
    CompletableFuture<List<AvailableCouponInfo>> queryAvailableCouponsAsync(Long userId, Long spuId);
}
