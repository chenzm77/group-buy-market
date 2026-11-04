package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.goods.app.integration.outbound.event.ProductChangedEvent;
import com.github.chenzm77.goods.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.domain.service.GoodsDomainService;
import com.github.chenzm77.goods.types.common.Constants;
import io.opentelemetry.context.Context;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
public class GoodsApplicationService {

    @Resource
    private ProductDomainService productDomainService;

    @Resource
    private ActivityDomainService activityDomainService;

    @Resource
    private IntegrationMessagePublisher integrationMessagePublisher;

    @Resource
    private GoodsDomainService goodsDomainService;

    public CompletableFuture<GoodsDomainService.ProductDetailResult> queryProductDetailAsync(Long userId, Long spuId) {
        Context requestContext = Context.current();
        return goodsDomainService.queryProductDetailAsync(userId, spuId)
                .thenApply(requestContext.wrapFunction(result -> {
                    log.debug("event=goods.detail.queried spuId={} userId={}", spuId, userId);
                    return result;
                }));
    }

    public ProductIndexSnapshot queryProductIndexSnapshot(Long spuId) {
        ProductIndexSnapshot snap = goodsDomainService.queryProductIndexSnapshot(spuId);
        log.debug("event=goods.index_snapshot.queried spuId={}", spuId);
        return snap;
    }

    @Transactional
    public Long createSpu(Spu spu) {
        Long spuId = productDomainService.createSpu(spu);
        publishProductChanged(spuId, "SPU_CREATED");
        return spuId;
    }

    @Transactional
    public void updateSpu(Spu spu) {
        productDomainService.updateSpu(spu);
        publishProductChanged(spu.getId(), "SPU_UPDATED");
    }

    @Transactional
    public void replaceSpuSpecs(Long spuId, List<SpecKey> specKeys) {
        productDomainService.replaceSpuSpecs(spuId, specKeys);
        publishProductChanged(spuId, "SPU_SPECS_REPLACED");
    }

    @Transactional
    public void deleteSpu(Long spuId) {
        productDomainService.deleteSpu(spuId);
        publishProductChanged(spuId, "SPU_DELETED");
    }

    @Transactional
    public Long createSku(Sku sku, List<Long> specValueIds) {
        Long skuId = productDomainService.createSku(sku, specValueIds);
        publishProductChanged(sku.getSpuId(), "SKU_CREATED");
        return skuId;
    }

    @Transactional
    public void updateSku(Sku sku) {
        productDomainService.updateSku(sku);
        publishProductChanged(sku.getSpuId(), "SKU_UPDATED");
    }

    @Transactional
    public void deleteSku(Long skuId, Long spuId) {
        productDomainService.deleteSku(skuId);
        publishProductChanged(spuId, "SKU_DELETED");
    }

    @Transactional
    public void createActivity(Activity activity) {
        activityDomainService.createActivity(activity);
        publishProductChanged(activity.getSpuId(), "ACTIVITY_CREATED");
    }

    @Transactional
    public void updateActivity(Activity activity) {
        activityDomainService.updateActivity(activity);
        publishProductChanged(activity.getSpuId(), "ACTIVITY_UPDATED");
    }

    @Transactional
    public void deleteActivity(Long activityId, Long spuId) {
        activityDomainService.deleteActivity(activityId);
        publishProductChanged(spuId, "ACTIVITY_DELETED");
    }

    @Transactional
    public void createActivityItem(ActivityItem item, Long spuId) {
        activityDomainService.createActivityItem(item);
        publishProductChanged(spuId, "ACTIVITY_ITEM_CREATED");
    }

    @Transactional
    public void updateActivityItem(ActivityItem item, Long spuId) {
        activityDomainService.updateActivityItem(item);
        publishProductChanged(spuId, "ACTIVITY_ITEM_UPDATED");
    }

    @Transactional
    public void deleteActivityItem(Long activityId, Long skuId, Long spuId) {
        activityDomainService.deleteActivityItem(activityId, skuId);
        publishProductChanged(spuId, "ACTIVITY_ITEM_DELETED");
    }

    private void publishProductChanged(Long spuId, String changeType) {
        ProductChangedEvent event = ProductChangedEvent.builder()
                .spuId(spuId)
                .changeType(changeType)
                .build();
        // 配置可被连续修改，因此不设置逻辑 dedupKey；每次真实提交都必须触发一次重建。
        integrationMessagePublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                event, String.valueOf(spuId), null, String.valueOf(spuId));
        log.info("event=goods.configuration_change.staged spuId={} changeType={}", spuId, changeType);
    }
}
