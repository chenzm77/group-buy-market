package com.github.chenzm77.order.app.pricing;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import com.github.chenzm77.order.domain.pricing.PriceChangedException;
import com.github.chenzm77.order.domain.pricing.PriceQuote;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1 阶段 5-A/5-B：订单权威计价服务。
 *
 * 规则（§1.1）：
 *  - 金额一律 Long、单位分；
 *  - goodsAmount = dealUnitPrice * quantity（普通价或活动价）；
 *  - 可选券经 marketing 校验；payableAmount = max(0, goodsAmount - couponDiscountAmount)。
 *
 * 服务端始终重算，不信任客户端金额；expectedPayableAmount 仅用于发现价格变化，
 * 不一致抛出 {@link PriceChangedException}（携带最新 quote，不创建任何预留）。
 */
@Component
public class OrderPricingPolicy {

    @Resource
    private GoodsProvider goodsProvider;

    @Resource
    private MarketingProvider marketingProvider;

    /**
     * 权威计价（STARTED 阶段）：goods 校验 + 券 preview 校验 → PriceQuote。
     * 用于 expectedPayableAmount 校验。券不可用/过期/金额超限由 marketing 抛出，禁止静默按原价下单。
     */
    public PriceQuote quote(CreateOrderCommandDTO request, Long userId) {
        GoodsInfo info = resolveGoods(request);
        long couponDiscount = 0L;
        if (request.getUserCouponId() != null) {
            couponDiscount = marketingProvider.previewCoupon(
                    userId, request.getUserCouponId(), request.getSpuId(), info.dealAmount);
        }
        return buildQuote(request, info, couponDiscount);
    }

    /**
     * 以已知券优惠金额生成权威报价（券预留成功后的最终快照）。
     * 不重新 preview（券已 RESERVING，preview 会因非 AVAILABLE 抛错）；金额来自 reserve/query 结果。
     */
    public PriceQuote quoteWithCouponDiscount(CreateOrderCommandDTO request, Long userId, Long couponDiscount) {
        GoodsInfo info = resolveGoods(request);
        long discount = couponDiscount == null ? 0L : couponDiscount;
        return buildQuote(request, info, discount);
    }

    /** 期望金额校验：不一致抛 PRICE_CHANGED（携带最新 quote），不创建任何预留 */
    public void assertPriceUnchanged(PriceQuote quote, Long expectedPayableAmount) {
        if (expectedPayableAmount != null && !expectedPayableAmount.equals(quote.getPayableAmount())) {
            throw new PriceChangedException(quote);
        }
    }

    /** 商品校验 + 金额基础计算（普通价/活动价、数量、溢出安全） */
    private GoodsInfo resolveGoods(CreateOrderCommandDTO request) {
        boolean isGroupBuy = Constants.OrderType.GROUP_BUY.equals(request.getOrderType());
        GoodsProvider.ProductInfo info = goodsProvider.validateProduct(
                request.getSpuId(), request.getSkuId(), request.getActivityId());
        if (!Boolean.TRUE.equals(info.getSpuOnShelf())) {
            throw new AppException(ResponseCode.PRODUCT_NOT_FOUND.getCode(), "商品已下架");
        }
        if (isGroupBuy && !Boolean.TRUE.equals(info.getActivityValid())) {
            throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "活动无效或已过期");
        }
        if (request.getQuantity() == null || request.getQuantity() <= 0) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "购买数量非法");
        }
        Long originalUnitPrice = info.getSkuPrice();
        if (originalUnitPrice == null) {
            throw new AppException(ResponseCode.SKU_NOT_FOUND.getCode(), "SKU不存在");
        }
        Long dealUnitPrice = (isGroupBuy && info.getActivityItemPrice() != null)
                ? info.getActivityItemPrice() : originalUnitPrice;

        // 溢出安全：Math.multiplyExact 在溢出时抛 ArithmeticException
        long goodsOriginalAmount = Math.multiplyExact(originalUnitPrice, request.getQuantity());
        long dealAmount = Math.multiplyExact(dealUnitPrice, request.getQuantity());
        long activityDiscount = Math.max(0, goodsOriginalAmount - dealAmount);

        return GoodsInfo.builder()
                .originalUnitPrice(originalUnitPrice).dealUnitPrice(dealUnitPrice)
                .goodsOriginalAmount(goodsOriginalAmount).dealAmount(dealAmount)
                .activityDiscount(activityDiscount).groupSize(info.getGroupSize())
                .build();
    }

    private PriceQuote buildQuote(CreateOrderCommandDTO request, GoodsInfo info, long couponDiscount) {
        long payableAmount = Math.max(0, info.dealAmount - couponDiscount);
        if (payableAmount == 0L) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "订单应付金额必须大于 0");
        }
        return PriceQuote.builder()
                .spuId(request.getSpuId()).skuId(request.getSkuId()).activityId(request.getActivityId())
                .orderType(request.getOrderType()).quantity(request.getQuantity())
                .originalUnitPrice(info.originalUnitPrice).dealUnitPrice(info.dealUnitPrice)
                .goodsOriginalAmount(info.goodsOriginalAmount).activityDiscountAmount(info.activityDiscount)
                .userCouponId(request.getUserCouponId()).couponDiscountAmount(couponDiscount)
                .payableAmount(payableAmount)
                .priceRuleVersion(Constants.PriceRuleVersion.V1)
                .quotedAt(System.currentTimeMillis())
                .groupSize(info.groupSize)
                .build();
    }

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    private static class GoodsInfo {
        Long originalUnitPrice;
        Long dealUnitPrice;
        long goodsOriginalAmount;
        long dealAmount;
        long activityDiscount;
        Integer groupSize;
    }
}
