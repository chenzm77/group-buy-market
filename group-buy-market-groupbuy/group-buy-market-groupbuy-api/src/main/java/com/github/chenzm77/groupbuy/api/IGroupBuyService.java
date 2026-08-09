package com.github.chenzm77.groupbuy.api;

import com.github.chenzm77.groupbuy.api.dto.*;

/** GroupBuy RPC 契约。v2.0：同步 RPC 仅保留请求类通信，通知类改为 MQ 异步。 */
public interface IGroupBuyService {

    /** 商品详情页拼团数据（同步） */
    ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request);

    // ===== v2.1 对称预留接口 =====
    /** 占团位-开团/参团（同步，订单创建前必须确认） */
    OccupyTeamSeatResponseDTO reserveTeamSeat(OccupyTeamSeatCommandDTO request);

    /** 订单创建后按 requestId 绑定 orderId（同步，必须尽快绑定） */
    void bindGroupOrder(BindGroupOrderRequestDTO request);

    /** 撤销预留（订单创建失败/补偿） */
    void cancelGroupReservation(CancelGroupReservationRequestDTO request);

    /** 查询预留状态 */
    GroupReservationDTO queryGroupReservation(QueryGroupReservationRequestDTO request);

    // ===== 旧接口（迁移后废弃） =====
    OccupyTeamSeatResponseDTO occupyTeamSeat(OccupyTeamSeatCommandDTO request);
    void bindOrder(BindGroupOrderCommandDTO request);
}
