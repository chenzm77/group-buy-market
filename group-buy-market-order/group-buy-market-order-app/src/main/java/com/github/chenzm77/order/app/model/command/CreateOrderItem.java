package com.github.chenzm77.order.app.model.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 下单请求中的单个 SKU 明细（一单一 SPU、多 SKU、同 SKU 合并） */
/** 创建订单用例中的 SKU 数量明细，不承担 RPC 序列化契约。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateOrderItem {

    private Long skuId;
    private Integer quantity;
}

