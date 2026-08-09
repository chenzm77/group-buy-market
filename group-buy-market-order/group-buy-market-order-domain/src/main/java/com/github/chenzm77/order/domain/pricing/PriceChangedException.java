package com.github.chenzm77.order.domain.pricing;

import com.github.chenzm77.order.types.exception.AppException;
import lombok.Getter;

/**
 * v2.1 阶段 5-A：客户端期望应付金额与服务端权威报价不一致。
 * 携带最新 quote，不创建任何资源预留；触发方不得进入 Saga 补偿流程。
 */
@Getter
public class PriceChangedException extends AppException {
    private static final long serialVersionUID = 1L;

    private final PriceQuote latestQuote;

    public PriceChangedException(PriceQuote latestQuote) {
        super("PRICE_CHANGED", "商品价格已变化，请刷新后重新下单");
        this.latestQuote = latestQuote;
    }
}
