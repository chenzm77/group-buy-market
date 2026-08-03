package com.github.chenzm77.fulfillment.api;

import com.github.chenzm77.fulfillment.api.dto.*;

/** Fulfillment RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IFulfillmentService {

    /** 管理员发货（RPC） */
    void shipFulfillment(ShipFulfillmentCommandDTO request);

    /** 管理员确认到货（RPC） */
    void arriveFulfillment(ArriveFulfillmentCommandDTO request);

    /** 查询履约单 */
    FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request);

    // === 以下为 v2.0 废弃的 RPC 方法，已改为 MQ Command ===
}
