package com.github.chenzm77.goods.app.port;

/** 管理端配置写入的并发边界。同一 SPU 先锁商品行，写完再校验可售性。 */
public interface ProductPublication {
    record IndexState(long productVersion, Integer status) {}

    void advanceIndexVersion(Long spuId);
    IndexState readIndexState(Long spuId);

    Long lockById(Long spuId);
    Long lockBySku(Long skuId);
    Long lockByActivity(Long activityId);

    boolean publishedWithoutSku(Long spuId);
    boolean enabledActivityWithoutSku(Long spuId);
}
