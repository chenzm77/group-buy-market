package com.github.chenzm77.marketing.trigger.rpc;

import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.*;
import com.github.chenzm77.marketing.app.service.OrderCouponApplicationService;
import com.github.chenzm77.marketing.app.service.CouponQueryApplicationService;
import com.github.chenzm77.marketing.app.service.LotteryApplicationService;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.marketing.trigger.Application;
import com.github.chenzm77.marketing.trigger.context.RpcUserContext;

import jakarta.annotation.Resource;
import java.util.List;

@DubboService(version = Application.SERVICE_VERSION)
public class MarketingServiceRpc implements IMarketingService {

    @Resource
    private CouponQueryApplicationService couponQueryApplicationService;

    @Resource
    private OrderCouponApplicationService orderCouponApplicationService;

    @Resource
    private LotteryApplicationService lotteryApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public List<AvailableCouponDTO> queryAvailableCoupons(Long userId, Long spuId) {
        return couponQueryApplicationService.queryAvailableCoupons(userId, spuId);
    }

    @Override
    public List<CouponPriceResultDTO> batchQueryBestCouponPrice(Long userId, List<SpuPriceContextDTO> contexts) {
        return couponQueryApplicationService.batchQueryBestCouponPrice(userId, contexts);
    }

    @Override
    public CouponPreviewDTO previewCoupon(PreviewCouponRequestDTO request) {
        return couponQueryApplicationService.previewCoupon(request);
    }

    @Override
    public DrawResponseDTO draw(DrawRequestDTO request) {
        // 用户不能通过请求体指定领奖人，身份只取可信上下文。
        Long userId = rpcUserContext.getUserIdRequired();
        if (request != null) request.setUserId(userId);
        return lotteryApplicationService.draw(request);
    }

    // ===== TCC 创建链路 =====
    @Override
    public TryReserveOrderCouponResponseDTO tryReserveOrderCoupon(TryReserveOrderCouponRequestDTO request) {
        return orderCouponApplicationService.tryReserveOrderCoupon(request);
    }

    @Override
    public CouponReservationDTO queryOrderCouponReservation(Long orderId) {
        return orderCouponApplicationService.queryOrderCouponReservation(orderId);
    }

    @Override
    public HomepageWheelDTO getHomepageWheel() {
        return lotteryApplicationService.getHomepageWheel();
    }

    @Override
    public Integer getRemainingDraws(LotteryActivityIdDTO request) {
        return lotteryApplicationService.getRemainingDraws(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public Long createCouponTemplate(CreateCouponTemplateDTO request) {
        return lotteryApplicationService.createCouponTemplate(request);
    }

    @Override
    public Long createLotteryActivity(CreateLotteryActivityDTO request) {
        return lotteryApplicationService.createLotteryActivity(request);
    }

    @Override
    public void stopLotteryActivity(LotteryActivityIdDTO request) {
        lotteryApplicationService.stopLotteryActivity(request);
    }
}
