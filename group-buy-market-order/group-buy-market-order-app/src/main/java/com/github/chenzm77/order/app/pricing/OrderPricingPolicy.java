package com.github.chenzm77.order.app.pricing;

import com.github.chenzm77.order.api.dto.CreateOrderItemDTO;
import com.github.chenzm77.order.app.process.model.NormalizedOrderRequest;
import com.github.chenzm77.order.app.acl.GoodsProvider;
import com.github.chenzm77.order.app.acl.MarketingProvider;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuote;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuoteItem;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.List;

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
     * 一次获取已校验的商品价格，聚合多 SKU 订单金额，可选券 preview。
     * 金额 Long 分；乘法 Math.multiplyExact，汇总 Math.addExact；payable<=0 拒绝。
     */
    public PriceQuote quote(NormalizedOrderRequest req, Long userId) {
        boolean isGroupBuy = Constants.OrderType.GROUP_BUY.equals(req.getOrderType());
        var skuIds = req.getItems().stream().map(CreateOrderItemDTO::getSkuId).toList();
        GoodsProvider.OrderProduct product = goodsProvider.queryOrderProduct(req.getSpuId(), skuIds, req.getActivityId());
        if (isGroupBuy && (product.groupSize() == null || product.groupSize() < 2)) {
            throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "活动成团人数无效",
                    ResponseCode.ACTIVITY_INVALID.getCategory());
        }
        List<PriceQuoteItem> items = new ArrayList<>();
        long goodsOriginalAmount = 0L;
        long activityDiscountAmount = 0L;
        long dealAmount = 0L;
        for (CreateOrderItemDTO item : req.getItems()) {
            GoodsProvider.SkuPrice price = product.skuPrices().get(item.getSkuId());
            if (price == null || price.skuPrice() == null) {
                throw new AppException(
                        ResponseCode.SKU_NOT_FOUND.getCode(), "SKU不存在 skuId=" + item.getSkuId(),
                        ResponseCode.SKU_NOT_FOUND.getCategory());
            }
            if (isGroupBuy && price.activityPrice() == null) {
                throw new AppException(
                        ResponseCode.ACTIVITY_INVALID.getCode(), "SKU 未配置到当前拼团活动 skuId=" + item.getSkuId(),
                        ResponseCode.ACTIVITY_INVALID.getCategory());
            }
            long originalUnitPrice = price.skuPrice();
            long dealUnitPrice = isGroupBuy ? price.activityPrice() : originalUnitPrice;
            long originalSubtotal = Math.multiplyExact(originalUnitPrice, item.getQuantity());
            long dealSubtotal = Math.multiplyExact(dealUnitPrice, item.getQuantity());
            long itemDiscount = Math.max(0L, originalSubtotal - dealSubtotal);
            items.add(PriceQuoteItem.builder()
                    .skuId(item.getSkuId()).quantity(item.getQuantity())
                    .spuName(price.spuName()).image(price.image()).specDescription(price.specDescription())
                    .originalUnitPrice(originalUnitPrice).dealUnitPrice(dealUnitPrice)
                    .originalSubtotal(originalSubtotal).activityDiscountSubtotal(itemDiscount)
                    .dealSubtotal(dealSubtotal).build());
            goodsOriginalAmount = Math.addExact(goodsOriginalAmount, originalSubtotal);
            activityDiscountAmount = Math.addExact(activityDiscountAmount, itemDiscount);
            dealAmount = Math.addExact(dealAmount, dealSubtotal);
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
                .groupSize(product.groupSize())
                .build();
    }

}
