package com.github.chenzm77.marketing.api;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;
import com.github.chenzm77.common.gateway.GatewayPlugin;

import com.github.chenzm77.marketing.api.dto.*;

import java.util.List;

/** Marketing RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IMarketingService {

    /** 查询用户在某 SPU 下的可用券 */
    List<AvailableCouponDTO> queryAvailableCoupons(Long userId, Long spuId) throws AppException;

    /** 一页一次批量最优券价（搜索个性化补价，短超时可降级） */
    List<CouponPriceResultDTO> batchQueryBestCouponPrice(Long userId, List<SpuPriceContextDTO> contexts) throws AppException;

    /** 下单计价前券预览（只校验，不改变券状态；不可降级） */
    CouponPreviewDTO previewCoupon(PreviewCouponRequestDTO request) throws AppException;

    // ===== TCC 创建链路（orderId 幂等） =====
    /** 按 orderId 预留券（Try）；无同步 Confirm/Cancel，走 MQ 决策事件 */
    TryReserveOrderCouponResponseDTO tryReserveOrderCoupon(TryReserveOrderCouponRequestDTO request) throws AppException;

    /** 对账只读查询（读取 Order 决策用） */
    CouponReservationDTO queryOrderCouponReservation(Long orderId) throws AppException;

    /** 抽奖（同步，requestId 幂等） */
    @GatewayApi(path = "/api/marketing/draw", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    DrawResponseDTO draw(DrawRequestDTO request) throws AppException;

    /** 首页只返回正在进行的转盘。没有活动时返回 null。 */
    @GatewayApi(path = "/api/marketing/wheel", method = GatewayHttpMethod.GET, access = GatewayAccess.PUBLIC,
            responsePlugins = @GatewayPlugin(name = "set-response-headers.v1", config = "{\"set\":{\"Cache-Control\":\"no-cache\"}}"))
    HomepageWheelDTO getHomepageWheel();

    @GatewayApi(path = "/api/marketing/wheel/remaining", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN,
            responsePlugins = @GatewayPlugin(name = "set-response-headers.v1", config = "{\"set\":{\"Cache-Control\":\"private, no-store\"}}"))
    Integer getRemainingDraws(LotteryActivityIdDTO request);

    @GatewayApi(path = "/api/admin/marketing/coupon-templates", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    Long createCouponTemplate(CreateCouponTemplateDTO request);

    @GatewayApi(path = "/api/admin/marketing/wheels", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    Long createLotteryActivity(CreateLotteryActivityDTO request);

    @GatewayApi(path = "/api/admin/marketing/wheels/stop", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void stopLotteryActivity(LotteryActivityIdDTO request);
}
