package com.github.chenzm77.marketing.trigger.rpc;

import com.github.chenzm77.marketing.api.v1_0_0.IMarketingService;
import com.github.chenzm77.marketing.api.v1_0_0.dto.*;
import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.marketing.trigger.Application;
import com.github.chenzm77.marketing.trigger.context.RpcUserContext;

import jakarta.annotation.Resource;
import java.util.List;

@DubboService(version = Application.SERVICE_VERSION)
public class MarketingServiceRpc implements IMarketingService {

    @Resource
    private MarketingApplicationService marketingApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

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
    public DrawResponseDTO draw(DrawRequestDTO request) {
        // 用户不能通过请求体指定领奖人，身份只取可信上下文。
        request.setUserId(rpcUserContext.getUserIdRequired());
        return marketingApplicationService.draw(request);
    }

    // ===== TCC 创建链路 =====
    @Override
    public TryReserveOrderCouponResponseDTO tryReserveOrderCoupon(TryReserveOrderCouponRequestDTO request) {
        return marketingApplicationService.tryReserveOrderCoupon(request);
    }

    @Override
    public CouponReservationDTO queryOrderCouponReservation(Long orderId) {
        return marketingApplicationService.queryOrderCouponReservation(orderId);
    }
}
