package com.github.chenzm77.order.domain.strategy.impl;

import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.domain.acl.GoodsProvider.ProductInfo;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.domain.acl.InventoryProvider.StockInfo;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.strategy.OrderPlaceContext;
import com.github.chenzm77.order.domain.strategy.OrderPlaceStrategy;
import com.github.chenzm77.order.domain.strategy.ReserveResult;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class NormalOrderPlaceStrategy implements OrderPlaceStrategy {

    @Resource
    private GoodsProvider goodsProvider;
    @Resource
    private InventoryProvider inventoryProvider;

    @Override
    public String orderType() {
        return Constants.OrderType.NORMAL;
    }

    @Override
    public void preValidate(OrderPlaceContext ctx) {
        // 校验商品（上架、SKU存在、价格）
        ProductInfo info = goodsProvider.validateProduct(ctx.getSpuId(), ctx.getSkuId(), null);
        if (!info.getSpuOnShelf())
            throw new AppException(ResponseCode.PRODUCT_NOT_FOUND.getCode(), "商品已下架");
        if (info.getSkuPrice() == null)
            throw new AppException(ResponseCode.SKU_NOT_FOUND.getCode(), "SKU不存在");

        // 校验价格
        long expectedAmount = info.getSkuPrice() * ctx.getQuantity();
        if (!Long.valueOf(expectedAmount).equals(ctx.getAmount())) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "价格不一致");
        }

        // 校验可售库存
        StockInfo stock = inventoryProvider.queryStock(ctx.getSkuId(), null);
        if (stock.getAvailableStock() < ctx.getQuantity()) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "库存不足");
        }
    }

    @Override
    public ReserveResult reserveResource(OrderPlaceContext ctx) {
        inventoryProvider.lockInventory(ctx.getRequestId(), ctx.getSkuId(), null, ctx.getQuantity());
        return ReserveResult.builder().build();
    }

    @Override
    public void afterOrderCreated(Order order, OrderPlaceContext ctx) {
        inventoryProvider.markDeductionSuccess(ctx.getRequestId(), order.getId());
    }
}
