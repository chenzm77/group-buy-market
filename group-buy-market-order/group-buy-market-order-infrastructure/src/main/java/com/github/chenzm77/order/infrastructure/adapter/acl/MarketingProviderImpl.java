package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.CouponPreviewDTO;
import com.github.chenzm77.marketing.api.dto.PreviewCouponRequestDTO;
import com.github.chenzm77.marketing.api.dto.TryReserveOrderCouponRequestDTO;
import com.github.chenzm77.order.app.acl.MarketingProvider;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * order → marketing 防腐层实现。
 * preview 只校验不改变状态；创建链路只调用 orderId TCC Try。
 * 券不可用（锁定/过期/不匹配）时 marketing 抛 AppException，由 Dubbo 透传到 order 侧，
 * 禁止静默按原价下单；券预留/绑定失败不得把订单返回成功。
 */
public class MarketingProviderImpl implements MarketingProvider {

    private final Supplier<IMarketingService> selectedMarketingService;

    public MarketingProviderImpl(Supplier<IMarketingService> selectedMarketingService) {
        this.selectedMarketingService = selectedMarketingService;
    }

    @Override
    public Long previewCoupon(Long userId, Long userCouponId, Long spuId, Long baseAmount) {
        CouponPreviewDTO preview = selectedMarketingService.get().previewCoupon(
                PreviewCouponRequestDTO.builder()
                        .userId(userId).userCouponId(userCouponId).spuId(spuId).baseAmount(baseAmount)
                        .build());
        return preview.getDiscountAmount();
    }

    @Override
    public CompletableFuture<CouponTryResult> tryReserveOrderCouponAsync(
            Long orderId, Long userId, Long userCouponId, Long spuId, Long baseAmount, Long expectedDiscountAmount) {
        var request = TryReserveOrderCouponRequestDTO.builder()
                .orderId(orderId).userId(userId).userCouponId(userCouponId).spuId(spuId)
                .baseAmount(baseAmount).expectedDiscountAmount(expectedDiscountAmount).build();
        IMarketingService marketingService = selectedMarketingService.get();
        return DubboAsyncCall.invoke(() -> marketingService.tryReserveOrderCoupon(request),
                response -> CouponTryResult.builder()
                        .orderId(response.getOrderId()).userCouponId(response.getUserCouponId())
                        .discountAmount(response.getDiscountAmount()).status(response.getStatus()).build());
    }
}
