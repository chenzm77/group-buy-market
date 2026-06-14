package com.github.chenzm77.order.domain.strategy.impl;

import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.domain.acl.GoodsProvider.ProductInfo;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider.OccupyResult;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.strategy.OrderPlaceContext;
import com.github.chenzm77.order.domain.strategy.OrderPlaceStrategy;
import com.github.chenzm77.order.domain.strategy.ReserveResult;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;

import javax.annotation.Resource;

public class GroupBuyOrderPlaceStrategy implements OrderPlaceStrategy {

    @Resource
    private GoodsProvider goodsProvider;
    @Resource
    private InventoryProvider inventoryProvider;
    @Resource
    private GroupBuyProvider groupBuyProvider;

    @Override
    public String orderType() {
        return Constants.OrderType.GROUP_BUY;
    }


    @Override
    public void preValidate(OrderPlaceContext ctx) {
        if (ctx.getActivityId() == null)
            throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "拼团订单需活动ID");
        ProductInfo info = goodsProvider.validateProduct(ctx.getSpuId(), ctx.getSkuId(), ctx.getActivityId());
        if (!info.getSaleable())
            throw new AppException(ResponseCode.PRODUCT_NOT_FOUND.getCode(), "商品不可售");
    }

    @Override
    public ReserveResult reserveResource(OrderPlaceContext ctx) {
        // 锁库存（SKU库存 + 活动限额）
        inventoryProvider.lockInventory(ctx.getRequestId(), ctx.getSkuId(), ctx.getActivityId(), ctx.getQuantity());
        // 占团位
        OccupyResult result = groupBuyProvider.occupyTeamSeat(
                ctx.getRequestId(), ctx.getUserId(), ctx.getActivityId(), ctx.getSkuId(),
                ctx.getGroupAction(), ctx.getTeamId(), null, 900L);
        return ReserveResult.builder()
                .teamId(result.getTeamId())
                .teamMemberId(result.getTeamMemberId())
                .build();
    }

    @Override
    public void afterOrderCreated(Order order, OrderPlaceContext ctx) {
        inventoryProvider.markDeductionSuccess(ctx.getRequestId(), order.getId());
        groupBuyProvider.bindOrder(order.getTeamMemberId(), order.getId());
    }

    @Override
    public void releaseResource(Order order) {
        inventoryProvider.releaseInventory(order.getId(), order.getSkuId(), order.getActivityId(), order.getQuantity());
        if (order.getTeamMemberId() != null)
            groupBuyProvider.cancelMember(order.getTeamMemberId());
    }
}
