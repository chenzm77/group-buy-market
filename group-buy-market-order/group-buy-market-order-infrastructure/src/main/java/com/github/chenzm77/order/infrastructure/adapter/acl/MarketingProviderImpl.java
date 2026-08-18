package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.CouponPreviewDTO;
import com.github.chenzm77.marketing.api.dto.PreviewCouponRequestDTO;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import com.github.chenzm77.order.app.process.exception.OrderCreationBusinessException;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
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

    @DubboReference(version = "1.0.0", check = false, timeout = 3000, retries = 1)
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
        com.github.chenzm77.marketing.api.dto.TryReserveOrderCouponResponseDTO resp;
        try {
            resp = marketingService.tryReserveOrderCoupon(
                        com.github.chenzm77.marketing.api.dto.TryReserveOrderCouponRequestDTO.builder()
                                .orderId(orderId).userId(userId).userCouponId(userCouponId).spuId(spuId)
                                .baseAmount(baseAmount).expectedDiscountAmount(expectedDiscountAmount).build());
        } catch (com.github.chenzm77.marketing.types.exception.AppException e) {
            String code = e.getCode();
            if (com.github.chenzm77.marketing.types.enums.ResponseCode.COUPON_RESERVATION_CONFLICT
                    .getCode().equals(code)) {
                code = "COUPON_RESERVATION_CONFLICT";
            } else if (com.github.chenzm77.marketing.types.enums.ResponseCode.INVALID_PARAMETER.getCode().equals(code)) {
                code = ResponseCode.INVALID_PARAMETER.getCode();
            }
            if ("7003".equals(code) || "7004".equals(code) || "7005".equals(code)
                    || "7006".equals(code) || "COUPON_RESERVATION_CONFLICT".equals(code)
                    || ResponseCode.INVALID_PARAMETER.getCode().equals(code)) {
                throw new OrderCreationBusinessException(code, e.getMessage());
            }
            throw new AppException(code, e.getMessage());
        }
        return CouponTryResult.builder().orderId(resp.getOrderId()).userCouponId(resp.getUserCouponId())
                .discountAmount(resp.getDiscountAmount()).status(resp.getStatus()).build();
    }
}
