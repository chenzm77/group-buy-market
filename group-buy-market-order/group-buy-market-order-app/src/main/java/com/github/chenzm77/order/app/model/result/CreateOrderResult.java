package com.github.chenzm77.order.app.model.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 下单流程的执行结果；对外响应字段由 RPC 层选择和组装。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateOrderResult {

    private Long orderId;
    private String orderNo;
    private String requestId;
    private String orderType;
    private String status;
}

