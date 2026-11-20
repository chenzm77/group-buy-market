package com.github.chenzm77.order.app.pricing;

import com.github.chenzm77.order.api.v1_0_0.dto.CreateOrderItemDTO;
import com.github.chenzm77.order.app.process.model.NormalizedOrderRequest;
import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import com.github.chenzm77.order.domain.pricing.PriceQuote;
import com.github.chenzm77.order.domain.pricing.PriceQuoteItem;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * v2.1 阶段 5-A/5-B：订单权威计价服务。
 *
 * 规则（§1.1）：
 *  - 金额一律 Long、单位分；
 *  - goodsAmount = dealUnitPrice * quantity（普通价或活动价）；
 *  - 可选券经 marketing 校验；payableAmount = max(0, goodsAmount - couponDiscountAmount)。
 *
 * 服务端始终重算，不信任客户端金额；expectedPayableAmount 仅用于发现价格变化，
 * 不一致抛出公共 AppException（PRICE_CHANGED，不创建任何预留）。
 */
@Component
public class OrderPricingPolicy {

    @Resource
    private GoodsProvider goodsProvider;

    @Resource
    private MarketingProvider marketingProvider;

    /** 期望金额校验：不一致抛 PRICE_CHANGED；客户端重新查价，不创建任何预留 */
    public void assertPriceUnchanged(PriceQuote quote, Long expectedPayableAmount) {
        if (expectedPayableAmount != null && !expectedPayableAmount.equals(quote.getPayableAmount())) {
            throw new AppException(ResponseCode.PRICE_CHANGED.getCode(),
                    ResponseCode.PRICE_CHANGED.getInfo(), ResponseCode.PRICE_CHANGED.getCategory());
        }
    }

    /**
     * 多 SKU 权威计价：逐项校验商品/活动价，聚合订单金额，可选券 preview。
     * 金额 Long 分；乘法 Math.multiplyExact，汇总 Math.addExact；payable<=0 拒绝。
     */
    public PriceQuote quote(NormalizedOrderRequest req, Long userId) {
        boolean isGroupBuy = Constants.OrderType.GROUP_BUY.equals(req.getOrderType());
        List<PriceQuoteItem> items = new ArrayList<>();
        long goodsOriginalAmount = 0L;
        long activityDiscountAmount = 0L;
        long dealAmount = 0L;
        Integer groupSize = null;
        for (CreateOrderItemDTO item : req.getItems()) {
            GoodsProvider.ProductInfo info = goodsProvider.validateProduct(req.getSpuId(), item.getSkuId(), req.getActivityId());
            if (!Boolean.TRUE.equals(info.getSpuOnShelf())) {
                throw new AppException(
                        ResponseCode.PRODUCT_NOT_FOUND.getCode(),
                        "商品已下架 skuId=" + item.getSkuId(),
                        ResponseCode.PRODUCT_NOT_FOUND.getCategory());
            }
            if (isGroupBuy && !Boolean.TRUE.equals(info.getActivityValid())) {
                throw new AppException(
                        ResponseCode.ACTIVITY_INVALID.getCode(),
                        "活动无效或已过期",
                        ResponseCode.ACTIVITY_INVALID.getCategory());
            }
            if (isGroupBuy && info.getActivityItemPrice() == null) {
                throw new AppException(
                        ResponseCode.ACTIVITY_INVALID.getCode(),
                        "SKU 未配置到当前拼团活动 skuId=" + item.getSkuId(),
                        ResponseCode.ACTIVITY_INVALID.getCategory());
            }
            Long originalUnitPrice = info.getSkuPrice();
            if (originalUnitPrice == null) {
                throw new AppException(
                        ResponseCode.SKU_NOT_FOUND.getCode(),
                        "SKU不存在 skuId=" + item.getSkuId(),
                        ResponseCode.SKU_NOT_FOUND.getCategory());
            }
            Long dealUnitPrice = isGroupBuy ? info.getActivityItemPrice() : originalUnitPrice;
            long originalSubtotal = Math.multiplyExact(originalUnitPrice, item.getQuantity());
            long dealSubtotal = Math.multiplyExact(dealUnitPrice, item.getQuantity());
            long itemDiscount = Math.max(0L, originalSubtotal - dealSubtotal);
            items.add(PriceQuoteItem.builder()
                    .skuId(item.getSkuId()).quantity(item.getQuantity())
                    .originalUnitPrice(originalUnitPrice).dealUnitPrice(dealUnitPrice)
                    .originalSubtotal(originalSubtotal).activityDiscountSubtotal(itemDiscount)
                    .dealSubtotal(dealSubtotal).build());
            goodsOriginalAmount = Math.addExact(goodsOriginalAmount, originalSubtotal);
            activityDiscountAmount = Math.addExact(activityDiscountAmount, itemDiscount);
            dealAmount = Math.addExact(dealAmount, dealSubtotal);
            if (groupSize == null) {
                groupSize = info.getGroupSize();
            } else if (isGroupBuy && !Objects.equals(groupSize, info.getGroupSize())) {
                throw new AppException(
                        ResponseCode.ACTIVITY_INVALID.getCode(),
                        "同一活动下 SKU 成团人数配置不一致 skuId=" + item.getSkuId(),
                        ResponseCode.ACTIVITY_INVALID.getCategory());
            }
        }
        long couponDiscount = 0L;
        if (req.getUserCouponId() != null) {
            couponDiscount = marketingProvider.previewCoupon(userId, req.getUserCouponId(), req.getSpuId(), dealAmount);
        }
        long payableAmount = Math.max(0L, dealAmount - couponDiscount);
        if (payableAmount == 0L) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "订单应付金额必须大于 0",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        return PriceQuote.builder()
                .spuId(req.getSpuId()).activityId(req.getActivityId()).orderType(req.getOrderType())
                .items(items)
                .goodsOriginalAmount(goodsOriginalAmount).activityDiscountAmount(activityDiscountAmount)
                .userCouponId(req.getUserCouponId()).couponDiscountAmount(couponDiscount)
                .payableAmount(payableAmount)
                .priceRuleVersion(Constants.PriceRuleVersion.V1)
                .quotedAt(System.currentTimeMillis())
                .groupSize(groupSize)
                .build();
    }

}
