package com.github.chenzm77.marketing.api;

import com.github.chenzm77.marketing.api.dto.*;

import java.util.List;

/** Marketing RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IMarketingService {

    /** 查询用户在某 SPU 下的可用券 */
    List<AvailableCouponDTO> queryAvailableCoupons(Long userId, Long spuId);

    /** 一页一次批量最优券价（搜索个性化补价，短超时可降级） */
    List<CouponPriceResultDTO> batchQueryBestCouponPrice(Long userId, List<SpuPriceContextDTO> contexts);

    /** 下单计价前券预览（只校验，不改变券状态；不可降级） */
    CouponPreviewDTO previewCoupon(PreviewCouponRequestDTO request);

    /** 下单前券预留（同步，不可降级） */
    ReserveCouponResponseDTO reserveCoupon(ReserveCouponRequestDTO request);

    /** 订单落库后绑定券 */
    void bindCouponOrder(BindCouponOrderRequestDTO request);

    /** 撤销券预留（下单失败/补偿） */
    void releaseCouponReservation(ReleaseCouponRequestDTO request);

    /** 查询券预留状态 */
    CouponReservationDTO queryCouponReservation(String requestId);

    /** 抽奖（同步，requestId 幂等） */
    DrawResponseDTO draw(DrawRequestDTO request);
}
