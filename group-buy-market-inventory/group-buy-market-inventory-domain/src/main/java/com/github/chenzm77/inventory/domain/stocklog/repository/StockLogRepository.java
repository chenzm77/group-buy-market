package com.github.chenzm77.inventory.domain.stocklog.repository;

import com.github.chenzm77.inventory.domain.stocklog.model.aggregate.StockLog;

public interface StockLogRepository {

    StockLog findByBizKeyAndBizType(String bizKey, String bizType);

    void save(StockLog log);
}
