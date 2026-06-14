package com.github.chenzm77.order.domain.strategy.impl;

import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.domain.acl.GoodsProvider.ProductInfo;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.strategy.OrderPlaceContext;
import com.github.chenzm77.order.domain.strategy.OrderPlaceStrategy;
import com.github.chenzm77.order.domain.strategy.ReserveResult;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;

import javax.annotation.Resource;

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
        ProductInfo info = goodsProvider.validateProduct(ctx.getSpuId(), ctx.getSkuId(), null);
        if (!info.getSaleable())
            throw new AppException(ResponseCode.PRODUCT_NOT_FOUND.getCode(), "商品不可售");
        if (!info.getPrice().equals(ctx.getAmount()))
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "价格不一致");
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
