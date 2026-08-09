package com.github.chenzm77.marketing.trigger.rpc;

import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.*;
import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;
import java.util.List;

@DubboService(version = "1.0.0")
public class MarketingServiceRpc implements IMarketingService {

    @Resource
    private MarketingApplicationService marketingApplicationService;

    @Override
    public List<AvailableCouponDTO> queryAvailableCoupons(Long userId, Long spuId) {
        return marketingApplicationService.queryAvailableCoupons(userId, spuId);
    }

    @Override
    public List<CouponPriceResultDTO> batchQueryBestCouponPrice(Long userId, List<SpuPriceContextDTO> contexts) {
        return marketingApplicationService.batchQueryBestCouponPrice(userId, contexts);
    }

    @Override
    public CouponPreviewDTO previewCoupon(PreviewCouponRequestDTO request) {
        return marketingApplicationService.previewCoupon(request);
    }

    @Override
    public ReserveCouponResponseDTO reserveCoupon(ReserveCouponRequestDTO request) {
        return marketingApplicationService.reserveCoupon(request);
    }

    @Override
    public void bindCouponOrder(BindCouponOrderRequestDTO request) {
        marketingApplicationService.bindCouponOrder(request);
    }

    @Override
    public void releaseCouponReservation(ReleaseCouponRequestDTO request) {
        marketingApplicationService.releaseCouponReservation(request);
    }

    @Override
    public CouponReservationDTO queryCouponReservation(String requestId) {
        return marketingApplicationService.queryCouponReservation(requestId);
    }

    @Override
    public DrawResponseDTO draw(DrawRequestDTO request) {
        return marketingApplicationService.draw(request);
    }
}
