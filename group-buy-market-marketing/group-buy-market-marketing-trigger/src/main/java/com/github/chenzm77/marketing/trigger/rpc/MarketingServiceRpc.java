package com.github.chenzm77.marketing.trigger.rpc;

import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.*;
import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import com.github.chenzm77.marketing.trigger.context.RpcUserContext;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

import java.util.List;

@DubboService(version = "1.0.0")
public class MarketingServiceRpc implements IMarketingService {

    @Resource
    private MarketingApplicationService marketingApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public List<AvailableCouponDTO> queryAvailableCoupons(Long userId, Long spuId) {
        return MarketingRpcAssembler.toAvailableCoupons(marketingApplicationService.queryAvailableCoupons(userId, spuId));
    }

    @Override
    public List<CouponPriceResultDTO> batchQueryBestCouponPrice(Long userId, List<SpuPriceContextDTO> contexts) {
        return MarketingRpcAssembler.toPriceResults(
                marketingApplicationService.batchQueryBestCouponPrice(
                        userId,
                        MarketingRpcAssembler.toPriceContexts(contexts)));
    }

    @Override
    public CouponPreviewDTO previewCoupon(PreviewCouponRequestDTO request) {
        return MarketingRpcAssembler.toPreview(
                request,
                marketingApplicationService.previewCoupon(
                        request.getUserId(),
                        request.getUserCouponId(),
                        request.getSpuId(),
                        request.getBaseAmount()));
    }

    @Override
    public DrawResponseDTO draw(DrawRequestDTO request) {
        // 用户不能通过请求体指定领奖人，身份只取可信上下文。
        request.setUserId(rpcUserContext.getUserIdRequired());
        return MarketingRpcAssembler.toDrawResponse(
                marketingApplicationService.draw(
                        request.getRequestId(),
                        request.getUserId(),
                        request.getLotteryActivityId()));
    }

    // ===== TCC 创建链路 =====
    @Override
    public TryReserveOrderCouponResponseDTO tryReserveOrderCoupon(TryReserveOrderCouponRequestDTO request) {
        return MarketingRpcAssembler.toReserveResponse(
                marketingApplicationService.tryReserveOrderCoupon(MarketingRpcAssembler.toReserveCommand(request)));
    }

    @Override
    public CouponReservationDTO queryOrderCouponReservation(Long orderId) {
        return MarketingRpcAssembler.toReservation(marketingApplicationService.queryOrderCouponReservation(orderId));
    }
}
