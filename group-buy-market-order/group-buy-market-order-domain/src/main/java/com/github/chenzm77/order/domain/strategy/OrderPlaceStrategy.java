package com.github.chenzm77.order.domain.strategy;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;

/** 下单策略接口：消除普通订单和拼团订单差异 */
public interface OrderPlaceStrategy {

    /** 前置校验（商品、SKU、价格、库存、活动/团队） */
    void preValidate(OrderPlaceContext ctx);

    /** 预留资源（锁库存/占团位），返回 teamId/teamMemberId 等 */
    ReserveResult reserveResource(OrderPlaceContext ctx);

    /** 订单创建后回调（回写库存/bindOrder） */
    void afterOrderCreated(Order order, OrderPlaceContext ctx);

    /** 释放资源（取消时） */
    default void releaseResource(Order order) {}

    /** 返回订单类型标识 */
    String orderType();
}
