package com.github.chenzm77.order.domain.strategy.impl;

import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.domain.acl.GoodsProvider.ProductInfo;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider.OccupyResult;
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

        if (ctx.getGroupAction() == null)
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "拼团订单需 groupAction");

        // 校验商品 + 活动
        ProductInfo info = goodsProvider.validateProduct(ctx.getSpuId(), ctx.getSkuId(), ctx.getActivityId());

        if (!info.getSpuOnShelf())
            throw new AppException(ResponseCode.PRODUCT_NOT_FOUND.getCode(), "商品已下架");

        if (!info.getActivityValid())
            throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "活动无效或已过期");

        // 校验价格（活动价优先）
        Long unitPrice = info.getActivityItemPrice() != null ? info.getActivityItemPrice() : info.getSkuPrice();
        if (unitPrice == null)
            throw new AppException(ResponseCode.SKU_NOT_FOUND.getCode(), "SKU不存在");

        if (!Long.valueOf(unitPrice * ctx.getQuantity()).equals(ctx.getAmount())) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "价格不一致");
        }

        // v2.1：开团 targetCount 必须来自活动 groupSize，禁止 null
        if (Constants.GroupAction.OPEN_TEAM.equals(ctx.getGroupAction())) {
            if (info.getGroupSize() == null || info.getGroupSize() <= 0) {
                throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "活动缺少成团人数配置");
            }
            ctx.setGroupSize(info.getGroupSize());
        }

        // 校验可售库存 + 活动限额
        StockInfo stock = inventoryProvider.queryStock(ctx.getSkuId(), ctx.getActivityId());

        if (stock.getAvailableStock() < ctx.getQuantity())
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "库存不足");

        if (stock.getAvailableQuota() != null && stock.getAvailableQuota() < ctx.getQuantity())
            throw new AppException(ResponseCode.QUOTA_INSUFFICIENT.getCode(), "活动限额不足");
    }

    @Override
    public ReserveResult reserveResource(OrderPlaceContext ctx) {
        inventoryProvider.lockInventory(ctx.getRequestId(), ctx.getSkuId(), ctx.getActivityId(), ctx.getQuantity());
        OccupyResult result = groupBuyProvider.occupyTeamSeat(
                ctx.getRequestId(), ctx.getUserId(), ctx.getActivityId(), ctx.getSkuId(),
                ctx.getGroupAction(), ctx.getTeamId(), ctx.getGroupSize(), 900L);
        return ReserveResult.builder().teamId(result.getTeamId()).teamMemberId(result.getTeamMemberId()).build();
    }

    @Override
    public void afterOrderCreated(Order order, OrderPlaceContext ctx) {
        inventoryProvider.markDeductionSuccess(ctx.getRequestId(), order.getId());
        groupBuyProvider.bindOrder(order.getTeamMemberId(), order.getId());
    }
}