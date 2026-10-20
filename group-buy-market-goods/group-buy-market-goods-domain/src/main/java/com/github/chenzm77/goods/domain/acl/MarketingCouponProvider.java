package com.github.chenzm77.goods.domain.acl;

import com.github.chenzm77.goods.domain.product.model.vo.AvailableCouponInfo;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Goods 到 Marketing 的防腐层；Domain 不依赖 Marketing API DTO。 */
public interface MarketingCouponProvider {
    CompletableFuture<List<AvailableCouponInfo>> queryAvailableCouponsAsync(Long userId, Long spuId);
}
