package com.github.chenzm77.order.domain.order.model.valueobject;

import com.alibaba.fastjson.JSON;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 订单创建时保存的成交价格快照，t_order.price_snapshot_json 的 quote 字段保留当次完整报价。 */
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
