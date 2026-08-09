package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.BindCouponOrderRequestDTO;
import com.github.chenzm77.marketing.api.dto.CouponPreviewDTO;
import com.github.chenzm77.marketing.api.dto.CouponReservationDTO;
import com.github.chenzm77.marketing.api.dto.PreviewCouponRequestDTO;
import com.github.chenzm77.marketing.api.dto.ReleaseCouponRequestDTO;
import com.github.chenzm77.marketing.api.dto.ReserveCouponRequestDTO;
import com.github.chenzm77.marketing.api.dto.ReserveCouponResponseDTO;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

/**
 * order → marketing 防腐层实现。
 * preview 只校验不改变状态；reserve/bind/release/query 与创建 Saga 的券生命周期一一对应。
 * 券不可用（锁定/过期/不匹配）时 marketing 抛 AppException，由 Dubbo 透传到 order 侧，
 * 禁止静默按原价下单；券预留/绑定失败不得把订单返回成功。
 */
@Component
public class MarketingProviderImpl implements MarketingProvider {

    @DubboReference(version = "1.0.0", check = false)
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
    public Long reserveCoupon(String requestId, Long userId, Long userCouponId, Long spuId, Long baseAmount) {
        ReserveCouponResponseDTO r = marketingService.reserveCoupon(
                ReserveCouponRequestDTO.builder()
                        .requestId(requestId).userId(userId).userCouponId(userCouponId)
                        .spuId(spuId).baseAmount(baseAmount)
                        .build());
        return r.getDiscountAmount();
    }

    @Override
    public void bindCouponOrder(String requestId, Long orderId) {
        marketingService.bindCouponOrder(
                BindCouponOrderRequestDTO.builder().requestId(requestId).orderId(orderId).build());
    }

    @Override
    public void releaseCouponReservation(String requestId, String reason) {
        marketingService.releaseCouponReservation(
                ReleaseCouponRequestDTO.builder().requestId(requestId).reason(reason).build());
    }

    @Override
    public Long queryCouponReservationDiscount(String requestId) {
        CouponReservationDTO reservation = marketingService.queryCouponReservation(requestId);
        return reservation == null ? null : reservation.getDiscountAmount();
    }
}
