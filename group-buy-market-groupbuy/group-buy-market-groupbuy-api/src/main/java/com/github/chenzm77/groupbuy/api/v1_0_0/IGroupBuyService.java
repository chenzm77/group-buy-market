package com.github.chenzm77.groupbuy.api.v1_0_0;

import com.github.chenzm77.common.exception.AppException;

import com.github.chenzm77.groupbuy.api.v1_0_0.dto.*;

/** GroupBuy RPC 契约。同步 RPC 仅保留请求类通信，通知类改为 MQ 异步。 */
public interface IGroupBuyService {

    String VERSION = "1.0.0";

    /** 商品详情页拼团数据（同步） */
    ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request) throws AppException;

    // ===== TCC 创建链路（orderId 幂等） =====
    /** 按 orderId 占团位（Try）；无同步 Confirm/Cancel，走 MQ 决策事件 */
    TryReserveGroupSeatResponseDTO tryReserveGroupSeat(TryReserveGroupSeatRequestDTO request) throws AppException;

    /** 对账只读查询（读取 Order 决策用） */
    GroupReservationDTO queryGroupOrderReservation(Long orderId) throws AppException;

}
