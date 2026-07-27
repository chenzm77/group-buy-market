package com.github.chenzm77.groupbuy.api;

import com.github.chenzm77.groupbuy.api.dto.*;

/** GroupBuy RPC 契约。v2.0：同步 RPC 仅保留请求类通信，通知类改为 MQ 异步。 */
public interface IGroupBuyService {

    /** 商品详情页拼团数据（同步） */
    ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request);

    /** 占团位-开团/参团（同步，订单创建前必须确认） */
    OccupyTeamSeatResponseDTO occupyTeamSeat(OccupyTeamSeatCommandDTO request);

    /** 订单创建后绑定 orderId（同步，必须尽快绑定） */
    void bindOrder(BindGroupOrderCommandDTO request);
}
