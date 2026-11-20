package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.marketing.api.v1_0_0.IMarketingService;
import com.github.chenzm77.marketing.api.v1_0_0.dto.CouponPreviewDTO;
import com.github.chenzm77.marketing.api.v1_0_0.dto.PreviewCouponRequestDTO;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

/**
 * order → marketing 防腐层实现。
 * preview 只校验不改变状态；创建链路只调用 orderId TCC Try。
 * 券不可用（锁定/过期/不匹配）时 marketing 抛 AppException，由 Dubbo 透传到 order 侧，
 * 禁止静默按原价下单；券预留/绑定失败不得把订单返回成功。
 */
@Component
public class MarketingProviderImpl implements MarketingProvider {

    @DubboReference(version = IMarketingService.VERSION, check = false, timeout = 3000, retries = 1)
    private IMarketingService marketingService;

    @Override
    public Long previewCoupon(Long userId, Long userCouponId, Long spuId, Long baseAmount) {
        CouponPreviewDTO preview = marketingService.previewCoupon(
                PreviewCouponRequestDTO.builder()
                        .userId(userId).userCouponId(userCouponId).spuId(spuId).baseAmount(baseAmount)
                        .build());
        return preview.getDiscountAmount();
    }

    @Override
    public CouponTryResult tryReserveOrderCoupon(Long orderId, Long userId, Long userCouponId, Long spuId,
                                                 Long baseAmount, Long expectedDiscountAmount) {
        var resp = marketingService.tryReserveOrderCoupon(
                    com.github.chenzm77.marketing.api.v1_0_0.dto.TryReserveOrderCouponRequestDTO.builder()
                            .orderId(orderId).userId(userId).userCouponId(userCouponId).spuId(spuId)
                            .baseAmount(baseAmount).expectedDiscountAmount(expectedDiscountAmount).build());
        return CouponTryResult.builder().orderId(resp.getOrderId()).userCouponId(resp.getUserCouponId())
                .discountAmount(resp.getDiscountAmount()).status(resp.getStatus()).build();
    }
}
