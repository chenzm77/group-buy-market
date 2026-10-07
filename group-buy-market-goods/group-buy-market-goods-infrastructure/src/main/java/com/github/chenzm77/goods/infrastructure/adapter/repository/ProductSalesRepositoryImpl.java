package com.github.chenzm77.goods.infrastructure.adapter.repository;

import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.model.entity.SalesEventLog;
import com.github.chenzm77.goods.domain.sales.repository.ProductSalesRepository;
import com.github.chenzm77.goods.infrastructure.dao.mapper.ProductSalesMapper;
import com.github.chenzm77.goods.infrastructure.dao.po.ProductSalesStatsPO;
import com.github.chenzm77.goods.infrastructure.dao.po.SalesEventLogPO;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;

@Repository
public class ProductSalesRepositoryImpl implements ProductSalesRepository {

    @Resource
    private ProductSalesMapper salesMapper;

    @Override
    public ProductSalesStats findBySpuId(Long spuId) {
        ProductSalesStatsPO po = salesMapper.selectBySpuId(spuId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public ProductSalesStats applyDelta(Long spuId, long effectiveDelta, long refundedDelta, long updateTime) {
        salesMapper.applyDelta(spuId, effectiveDelta, refundedDelta, updateTime);
        return findBySpuId(spuId);
    }

    @Override
    public boolean tryInsertEventLog(SalesEventLog log) {
        return salesMapper.insertEventLog(toPO(log)) == 1;
    }

    private ProductSalesStats toEntity(ProductSalesStatsPO po) {
        return ProductSalesStats.builder()
                .spuId(po.getSpuId())
                .effectiveSaleQuantity(po.getEffectiveSaleQuantity())
                .refundedQuantity(po.getRefundedQuantity())
                .version(po.getVersion())
                .updateTime(po.getUpdateTime())
                .build();
    }

    private SalesEventLogPO toPO(SalesEventLog log) {
        return SalesEventLogPO.builder()
                .eventId(log.getEventId()).messageType(log.getMessageType())
                .orderId(log.getOrderId()).spuId(log.getSpuId()).createTime(log.getCreateTime())
                .build();
    }
}
