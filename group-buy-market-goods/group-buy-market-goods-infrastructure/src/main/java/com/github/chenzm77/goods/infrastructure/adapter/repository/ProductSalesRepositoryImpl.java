package com.github.chenzm77.goods.infrastructure.adapter.repository;

import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.model.entity.SalesEventLog;
import com.github.chenzm77.goods.domain.sales.repository.ProductSalesRepository;
import com.github.chenzm77.goods.infrastructure.dao.ProductSalesMapper;
import com.github.chenzm77.goods.infrastructure.dao.po.ProductSalesStatsPO;
import com.github.chenzm77.goods.infrastructure.dao.po.SalesEventLogPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;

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
    public void save(ProductSalesStats stats) {
        salesMapper.upsertStats(toPO(stats));
    }

    @Override
    public boolean existsEventLog(Long orderId, String messageType) {
        return salesMapper.countEventLog(orderId, messageType) > 0;
    }

    @Override
    public void insertEventLog(SalesEventLog log) {
        salesMapper.insertEventLog(toPO(log));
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

    private ProductSalesStatsPO toPO(ProductSalesStats s) {
        return ProductSalesStatsPO.builder()
                .spuId(s.getSpuId())
                .effectiveSaleQuantity(s.getEffectiveSaleQuantity())
                .refundedQuantity(s.getRefundedQuantity())
                .version(s.getVersion())
                .updateTime(s.getUpdateTime())
                .build();
    }

    private SalesEventLogPO toPO(SalesEventLog log) {
        return SalesEventLogPO.builder()
                .eventId(log.getEventId()).messageType(log.getMessageType())
                .orderId(log.getOrderId()).spuId(log.getSpuId()).createTime(log.getCreateTime())
                .build();
    }
}
