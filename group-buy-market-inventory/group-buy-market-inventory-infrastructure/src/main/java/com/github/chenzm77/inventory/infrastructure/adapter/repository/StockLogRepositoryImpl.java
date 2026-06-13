package com.github.chenzm77.inventory.infrastructure.adapter.repository;

import com.github.chenzm77.inventory.domain.stocklog.model.aggregate.StockLog;
import com.github.chenzm77.inventory.domain.stocklog.repository.StockLogRepository;
import com.github.chenzm77.inventory.infrastructure.dao.StockLogMapper;
import com.github.chenzm77.inventory.infrastructure.dao.po.StockLogPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;

@Repository
public class StockLogRepositoryImpl implements StockLogRepository {

    @Resource
    private StockLogMapper stockLogMapper;

    @Override
    public StockLog findByBizKeyAndBizType(String bizKey, String bizType) {
        StockLogPO po = stockLogMapper.selectByBizKeyAndBizType(bizKey, bizType);
        return po == null ? null : toEntity(po);
    }

    @Override
    public void save(StockLog log) {
        stockLogMapper.insert(toPO(log));
    }

    private StockLog toEntity(StockLogPO po) {
        return StockLog.builder()
                .id(po.getId()).bizKey(po.getBizKey()).bizType(po.getBizType())
                .skuId(po.getSkuId()).activityId(po.getActivityId()).quantity(po.getQuantity())
                .createTime(po.getCreateTime())
                .build();
    }

    private StockLogPO toPO(StockLog log) {
        StockLogPO po = new StockLogPO();
        po.setId(log.getId());
        po.setBizKey(log.getBizKey());
        po.setBizType(log.getBizType());
        po.setSkuId(log.getSkuId());
        po.setActivityId(log.getActivityId());
        po.setQuantity(log.getQuantity());
        po.setCreateTime(log.getCreateTime());
        return po;
    }
}
