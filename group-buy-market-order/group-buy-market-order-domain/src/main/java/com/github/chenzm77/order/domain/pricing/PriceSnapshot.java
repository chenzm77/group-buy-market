package com.github.chenzm77.order.domain.pricing;

import com.alibaba.fastjson.JSON;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * v2.1 阶段 5-A：订单持久价格快照。
 *
 * 与 PriceQuote 同构，序列化后存入 t_order.price_snapshot_json，
 * 用于解释历史成交金额；对应列（original_amount 等）为结构化的可查询镜像。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PriceSnapshot implements Serializable {
    private static final long serialVersionUID = 1L;

    private PriceQuote quote;

    public static PriceSnapshot of(PriceQuote quote) {
        return new PriceSnapshot(quote);
    }

    public String toJson() {
        return JSON.toJSONString(this);
    }

    public static PriceSnapshot fromJson(String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        return JSON.parseObject(json, PriceSnapshot.class);
    }
}
