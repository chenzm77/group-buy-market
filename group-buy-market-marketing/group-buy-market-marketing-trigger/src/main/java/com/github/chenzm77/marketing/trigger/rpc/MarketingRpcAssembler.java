package com.github.chenzm77.marketing.trigger.rpc;

import com.github.chenzm77.marketing.api.dto.AvailableCouponDTO;
import com.github.chenzm77.marketing.api.dto.CouponPreviewDTO;
import com.github.chenzm77.marketing.api.dto.CouponPriceResultDTO;
import com.github.chenzm77.marketing.api.dto.CouponReservationDTO;
import com.github.chenzm77.marketing.api.dto.DrawResponseDTO;
import com.github.chenzm77.marketing.api.dto.PreviewCouponRequestDTO;
import com.github.chenzm77.marketing.api.dto.SpuPriceContextDTO;
import com.github.chenzm77.marketing.api.dto.TryReserveOrderCouponRequestDTO;
import com.github.chenzm77.marketing.api.dto.TryReserveOrderCouponResponseDTO;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.service.model.CouponPriceResult;
import com.github.chenzm77.marketing.domain.service.model.OrderCouponReservationCommand;
import com.github.chenzm77.marketing.domain.service.model.OrderCouponReservationResult;
import com.github.chenzm77.marketing.domain.service.model.SpuPriceContext;
import com.github.chenzm77.marketing.types.common.Constants;

import java.util.List;
import java.util.stream.Collectors;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class MarketingRpcAssembler {

    private MarketingRpcAssembler() {
    }

    static CouponPriceResultDTO toPriceResultDTO(CouponPriceResult result) {
        return CouponPriceResultDTO.builder().spuId(result.getSpuId())
                .couponAvailable(result.getCouponAvailable()).userCouponId(result.getUserCouponId())
                .discountAmount(result.getDiscountAmount()).normalCouponPrice(result.getNormalCouponPrice())
                .groupCouponPrice(result.getGroupCouponPrice()).build();
    }

    static List<AvailableCouponDTO> toAvailableCoupons(List<UserCoupon> coupons) {
        return coupons.stream()
                .map(c -> AvailableCouponDTO.builder()
                        .userCouponId(c.getUserCouponId()).templateId(c.getTemplateId())
                        .spuId(c.getSpuId()).discountAmount(c.getDiscountAmountSnapshot())
                        .validUntil(c.getValidUntil()).build())
                .collect(Collectors.toList());
    }

    static List<SpuPriceContext> toPriceContexts(List<SpuPriceContextDTO> contexts) {
        if (contexts == null) return null;
        return contexts.stream()
                .map(c -> SpuPriceContext.builder().spuId(c.getSpuId())
                        .normalMinPrice(c.getNormalMinPrice()).groupMinPrice(c.getGroupMinPrice()).build())
                .collect(Collectors.toList());
    }

    static List<CouponPriceResultDTO> toPriceResults(List<CouponPriceResult> results) {
        return results.stream().map(MarketingRpcAssembler::toPriceResultDTO).collect(Collectors.toList());
    }

    static CouponPreviewDTO toPreview(PreviewCouponRequestDTO request, Long discount) {
        return CouponPreviewDTO.builder().userCouponId(request.getUserCouponId())
                .spuId(request.getSpuId()).discountAmount(discount).available(true).build();
    }

    static DrawResponseDTO toDrawResponse(DrawRecord record) {
        return DrawResponseDTO.builder().drawId(record.getDrawId()).result(record.getResult())
                .prizeId(record.getPrizeId())
                .prizeType(Constants.DrawResult.HIT.equals(record.getResult())
                        ? Constants.LotteryPrizeType.COUPON : Constants.LotteryPrizeType.NONE)
                .userCouponId(record.getUserCouponId()).build();
    }

    static OrderCouponReservationCommand toReserveCommand(TryReserveOrderCouponRequestDTO request) {
        return OrderCouponReservationCommand.builder().orderId(request.getOrderId())
                .userId(request.getUserId()).userCouponId(request.getUserCouponId())
                .spuId(request.getSpuId()).baseAmount(request.getBaseAmount())
                .expectedDiscountAmount(request.getExpectedDiscountAmount()).build();
    }

    static TryReserveOrderCouponResponseDTO toReserveResponse(OrderCouponReservationResult result) {
        return TryReserveOrderCouponResponseDTO.builder().orderId(result.getOrderId())
                .userCouponId(result.getUserCouponId()).discountAmount(result.getDiscountAmount())
                .status(result.getStatus()).build();
    }

    static CouponReservationDTO toReservation(OrderCoupon branch) {
        if (branch == null) return null;
        return CouponReservationDTO.builder().requestId(null).userCouponId(branch.getUserCouponId())
                .orderId(branch.getOrderId()).spuId(branch.getSpuId())
                .discountAmount(branch.getDiscountAmountSnapshot()).status(branch.getStatus()).build();
    }
}

