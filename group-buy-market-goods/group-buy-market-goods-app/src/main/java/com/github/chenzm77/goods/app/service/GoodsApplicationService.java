package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.api.dto.ActivityCommandDTO;
import com.github.chenzm77.goods.api.dto.ActivityDTO;
import com.github.chenzm77.goods.api.dto.ActivityItemCommandDTO;
import com.github.chenzm77.goods.api.dto.ActivityItemDTO;
import com.github.chenzm77.goods.api.dto.ActivityStatsDTO;
import com.github.chenzm77.goods.api.dto.CouponInfoDTO;
import com.github.chenzm77.goods.api.dto.CreateSkuCommandDTO;
import com.github.chenzm77.goods.api.dto.CreateSpuCommandDTO;
import com.github.chenzm77.goods.api.dto.IdCommandDTO;
import com.github.chenzm77.goods.api.dto.OrderProductDTO;
import com.github.chenzm77.goods.api.dto.OrderProductRequestDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import com.github.chenzm77.goods.api.dto.ProductIndexSnapshotDTO;
import com.github.chenzm77.goods.api.dto.ProductIndexSnapshotRequestDTO;
import com.github.chenzm77.goods.api.dto.ReplaceSpuSpecsCommandDTO;
import com.github.chenzm77.goods.api.dto.SkuDTO;
import com.github.chenzm77.goods.api.dto.SkuSpecDTO;
import com.github.chenzm77.goods.api.dto.SpecKeyDTO;
import com.github.chenzm77.goods.api.dto.SpecKeyDefinitionDTO;
import com.github.chenzm77.goods.api.dto.SpecValueDTO;
import com.github.chenzm77.goods.api.dto.SpecValueDefinitionDTO;
import com.github.chenzm77.goods.api.dto.UpdateSkuCommandDTO;
import com.github.chenzm77.goods.api.dto.UpdateSpuCommandDTO;
import com.github.chenzm77.goods.api.dto.WaitingTeamDTO;
import com.github.chenzm77.goods.app.acl.AvailableCouponInfo;
import com.github.chenzm77.goods.app.acl.GroupBuyActivityStatsProvider;
import com.github.chenzm77.goods.app.acl.GroupBuyShopDetail;
import com.github.chenzm77.goods.app.acl.GroupBuyTeamBrief;
import com.github.chenzm77.goods.app.acl.InventoryStockProvider;
import com.github.chenzm77.goods.app.acl.MarketingCouponProvider;
import com.github.chenzm77.goods.app.acl.SaleableInventoryVO;
import com.github.chenzm77.goods.app.integration.outbound.event.ProductChangedEvent;
import com.github.chenzm77.goods.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.goods.app.port.ProductPublication;
import com.github.chenzm77.goods.app.port.ProductDetailCache;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.service.SalesDomainService;
import com.github.chenzm77.goods.types.common.Constants;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import io.opentelemetry.context.Context;
import jakarta.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
public class GoodsApplicationService {

    @Resource
    private ProductDomainService productDomainService;

    @Resource
    private ProductPublication publication;

    @Resource
    private ProductDetailCache productDetailCache;

    @Resource
    private ActivityDomainService activityDomainService;

    @Resource
    private IntegrationMessagePublisher integrationMessagePublisher;

    @Resource
    private SalesDomainService salesDomainService;

    @Resource
    private InventoryStockProvider inventoryStockProvider;

    @Resource
    private GroupBuyActivityStatsProvider groupBuyActivityStatsProvider;

    @Resource
    private MarketingCouponProvider marketingCouponProvider;

    @Resource
    private PlatformTransactionManager transactionManager;

    public CompletableFuture<ProductDetailDTO> queryProductDetailAsync(Long userId, ProductDetailRequestDTO request) {
        if (request == null || request.getSpuId() == null || request.getSpuId() <= 0) {
            ResponseCode invalid = ResponseCode.INVALID_PARAMETER;
            throw new AppException(invalid.getCode(), "商品详情需要有效的 SPU", invalid.getCategory());
        }
        Context requestContext = Context.current();
        Long spuId = request.getSpuId();
        Spu spu = productDetailCache.requireSpu(spuId);
        if (!spu.isSearchable() && !Integer.valueOf(2).equals(spu.getStatus())) {
            throw new AppException(ResponseCode.SPU_NOT_FOUND.getCode(), ResponseCode.SPU_NOT_FOUND.getInfo(),
                    ResponseCode.SPU_NOT_FOUND.getCategory());
        }
        Activity activity = activityDomainService.getCurrentActivity(spuId);
        Long activityId = activity == null ? null : activity.getId();

        // 三个 RPC 独立发起，本地销量查询与它们并行推进。
        CompletableFuture<GroupBuyShopDetail> groupBuyFuture = activity == null
                ? CompletableFuture.completedFuture(null)
                : groupBuyActivityStatsProvider.queryShopDetailAsync(activityId);
        List<Long> skuIds = spu.getSkus() == null ? Collections.emptyList()
                : spu.getSkus().stream().map(Sku::getId).toList();
        CompletableFuture<List<SaleableInventoryVO>> inventoryFuture = skuIds.isEmpty()
                ? CompletableFuture.completedFuture(Collections.emptyList())
                : inventoryStockProvider.batchQuerySaleableInventoryAsync(skuIds, activityId);
        CompletableFuture<List<AvailableCouponInfo>> couponFuture = userId == null
                ? CompletableFuture.completedFuture(Collections.emptyList())
                : marketingCouponProvider.queryAvailableCouponsAsync(userId, spuId);

        ProductSalesStats salesStats = salesDomainService.findStatsBySpuId(spuId);
        long sales = cumulativeSales(salesStats);
        return CompletableFuture.allOf(groupBuyFuture, inventoryFuture, couponFuture)
                .handle(requestContext.wrapFunction((ignored, error) -> {
                    ProductDetailDTO detail = assembleProductDetail(userId, spu, activity, sales,
                            groupBuyFuture, inventoryFuture, couponFuture);
                    log.debug("event=goods.detail.queried spuId={} userId={}", spuId, userId);
                    return detail;
                }));
    }

    @Transactional(readOnly = true)
    public OrderProductDTO queryOrderProduct(OrderProductRequestDTO request) {
        if (request == null || request.getSpuId() == null || request.getSpuId() <= 0
                || request.getSkuIds() == null || request.getSkuIds().isEmpty()
                || request.getSkuIds().stream().anyMatch(id -> id == null || id <= 0)) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "下单商品需要有效的 SPU 和 SKU",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }

        Spu spu = productDomainService.requireSpu(request.getSpuId());
        if (!spu.isSearchable()) {
            throw new AppException(ResponseCode.PRODUCT_NOT_SALEABLE.getCode(), "商品未上架",
                    ResponseCode.PRODUCT_NOT_SALEABLE.getCategory());
        }
        Activity activity = activityDomainService.getCurrentActivity(spu.getId());
        Long activeId = activity == null ? null : activity.getId();
        if (!Objects.equals(activeId, request.getActivityId())) {
            String message = request.getActivityId() == null ? "商品正在拼团，须按活动下单" : "拼团活动已变更或结束";
            throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), message,
                    ResponseCode.ACTIVITY_INVALID.getCategory());
        }

        Map<Long, Sku> skus = spu.getSkus() == null ? Map.of() : spu.getSkus().stream()
                .collect(Collectors.toMap(Sku::getId, sku -> sku));
        Map<Long, ActivityItem> activityItems = activity == null || activity.getItems() == null ? Map.of()
                : activity.getItems().stream().collect(Collectors.toMap(ActivityItem::getSkuId, item -> item));
        List<OrderProductDTO.SkuPrice> prices = request.getSkuIds().stream().distinct()
                .map(skuId -> toOrderSkuPrice(spu, skuId, skus.get(skuId), activityItems.get(skuId), activity != null))
                .toList();
        return OrderProductDTO.builder().skuPrices(prices)
                .groupSize(activity == null ? null : activity.getGroupSize()).build();
    }

    private OrderProductDTO.SkuPrice toOrderSkuPrice(Spu spu, Long skuId, Sku sku, ActivityItem item, boolean groupBuy) {
        if (sku == null) {
            throw new AppException(ResponseCode.SKU_NOT_FOUND.getCode(), "SKU 不属于当前商品 skuId=" + skuId,
                    ResponseCode.SKU_NOT_FOUND.getCategory());
        }
        if (!sku.isEnabled() || sku.getPrice() == null || sku.getPrice() <= 0) {
            throw new AppException(ResponseCode.PRODUCT_NOT_SALEABLE.getCode(), "SKU 不可售 skuId=" + skuId,
                    ResponseCode.PRODUCT_NOT_SALEABLE.getCategory());
        }
        if (groupBuy && (item == null || item.getSeckillPrice() == null || item.getSeckillPrice() <= 0)) {
            throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "SKU 未配置有效活动价 skuId=" + skuId,
                    ResponseCode.ACTIVITY_INVALID.getCategory());
        }
        String specs = sku.getSpecs() == null ? "" : sku.getSpecs().stream()
                .map(spec -> spec.getSpecName() + "：" + spec.getSpecValue()).collect(Collectors.joining(" / "));
        String image = sku.getImage() == null || sku.getImage().isBlank() ? spu.getMainImage() : sku.getImage();
        return OrderProductDTO.SkuPrice.builder().skuId(skuId).skuPrice(sku.getPrice())
                .spuName(spu.getName()).image(image).specDescription(specs)
                .activityPrice(item == null ? null : item.getSeckillPrice()).build();
    }

    // 商品版本和所有关联数据必须来自同一份数据库快照。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProductIndexSnapshotDTO queryProductIndexSnapshot(ProductIndexSnapshotRequestDTO request) {
        Long spuId = request.getSpuId();
        var state = publication.readIndexState(spuId);
        ProductSalesStats stats = salesDomainService.findStatsBySpuId(spuId);
        if (!Integer.valueOf(1).equals(state.status())) {
            // 物理删除后仍可回答最新版本，防止迟到的上架快照复活商品。
            return ProductIndexSnapshotDTO.builder().spuId(spuId).productVersion(state.productVersion())
                    .status(state.status() == null ? 2 : state.status()).sales(toIndexSales(stats))
                    .skuPrices(List.of()).activities(List.of()).build();
        }
        Spu spu = productDomainService.requireSpu(spuId);
        ProductIndexSnapshotDTO snapshot = ProductIndexSnapshotDTO.builder()
                .productVersion(state.productVersion())
                .spuId(spu.getId()).name(spu.getName()).tags(spu.getTags())
                .mainImage(spu.getMainImage()).status(spu.getStatus()).createTime(spu.getCreateTime())
                .skuPrices(spu.getSkus() == null ? Collections.emptyList()
                        : spu.getSkus().stream()
                                .map(sku -> ProductIndexSnapshotDTO.SkuPriceItem.builder()
                                        .skuId(sku.getId()).price(sku.getPrice()).status(sku.getStatus()).build())
                                .collect(Collectors.toList()))
                .activities(activityDomainService.getScheduledPrices(spuId).stream()
                        .map(period -> ProductIndexSnapshotDTO.ActivitySnapshot.builder()
                                .activityId(period.activityId()).startTime(period.startTime())
                                .endTime(period.endTime()).minPrice(period.minPrice()).build())
                        .collect(Collectors.toList()))
                .sales(toIndexSales(stats))
                .build();
        log.debug("event=goods.index_snapshot.queried spuId={}", spuId);
        return snapshot;
    }

    private ProductIndexSnapshotDTO.SalesSnapshot toIndexSales(ProductSalesStats stats) {
        return ProductIndexSnapshotDTO.SalesSnapshot.builder()
                .effective(cumulativeSales(stats))
                .version(stats == null || stats.getVersion() == null ? 0L : stats.getVersion())
                .build();
    }

    private long cumulativeSales(ProductSalesStats stats) {
        return stats == null || stats.getEffectiveSaleQuantity() == null ? 0L : stats.getEffectiveSaleQuantity();
    }

    @Transactional
    public Long createSpu(CreateSpuCommandDTO request) {
        Long spuId = productDomainService.createSpu(toCreateSpu(request));
        publishProductChanged(spuId, "SPU_CREATED");
        return spuId;
    }

    @Transactional
    public void updateSpu(UpdateSpuCommandDTO request) {
        publication.lockById(request.getSpuId());
        productDomainService.updateSpu(toUpdateSpu(request));
        publishProductChanged(request.getSpuId(), "SPU_UPDATED");
    }

    @Transactional
    public void replaceSpuSpecs(ReplaceSpuSpecsCommandDTO request) {
        productDomainService.replaceSpuSpecs(request.getSpuId(), toSpecKeys(request.getSpecKeys()));
        publishProductChanged(request.getSpuId(), "SPU_SPECS_REPLACED");
    }

    @Transactional
    public void deleteSpu(IdCommandDTO request) {
        Long spuId = request.getId();
        productDomainService.deleteSpu(spuId);
        publishProductChanged(spuId, "SPU_DELETED");
    }

    @Transactional
    public Long createSku(CreateSkuCommandDTO request) {
        Long skuId = productDomainService.createSku(toCreateSku(request), request.getSpecValueIds());
        publishProductChanged(request.getSpuId(), "SKU_CREATED");
        return skuId;
    }

    @Transactional
    public void updateSku(UpdateSkuCommandDTO request) {
        publication.lockById(request.getSpuId());
        productDomainService.updateSku(toUpdateSku(request));
        requireSaleableConfiguration(request.getSpuId());
        publishProductChanged(request.getSpuId(), "SKU_UPDATED");
    }

    @Transactional
    public void deleteSku(IdCommandDTO request) {
        Long skuId = request.getId();
        publication.lockBySku(skuId);
        Long spuId = productDomainService.deleteSku(skuId);
        if (spuId != null) {
            requireSaleableConfiguration(spuId);
            publishProductChanged(spuId, "SKU_DELETED");
        }
    }

    public Long createActivity(ActivityCommandDTO request) {
        Map<Long, Integer> quotas = validateActivityCreation(request);
        int finalStatus = request.getStatus() == null ? 1 : request.getStatus();
        Activity activity = toActivity(request);
        activity.setItems(request.getItems().stream().map(this::toActivityItem).toList());
        activity.setCreationRequestId(request.getRequestId());
        activity.setCreationFingerprint(activityCreationFingerprint(activity, finalStatus, quotas));
        activity.setStatus(Activity.INITIALIZING);

        TransactionTemplate transactions = new TransactionTemplate(transactionManager);
        Activity savedActivity = saveActivityForInitialization(transactions, activity, finalStatus);
        if (!activity.getCreationFingerprint().equals(savedActivity.getCreationFingerprint())) {
            throw new AppException(ResponseCode.DUPLICATE_KEY.getCode(),
                    "同一 requestId 已用于另一份活动配置", ResponseCode.DUPLICATE_KEY.getCategory());
        }
        Long activityId = savedActivity.getId();
        if (savedActivity.isInitializing()) {
            // 草稿先提交。RPC 超时后，同一请求可以继续初始化原活动。
            inventoryStockProvider.initializeActivityQuotas(activityId, quotas);
            transactions.executeWithoutResult(transaction -> {
                publication.lockById(savedActivity.getSpuId());
                if (activityDomainService.finishInitialization(activityId, finalStatus)) {
                    if (finalStatus == 1) requireSaleableConfiguration(savedActivity.getSpuId());
                    publishProductChanged(savedActivity.getSpuId(), "ACTIVITY_CREATED");
                }
            });
        }
        return activityId;
    }

    private Activity saveActivityForInitialization(TransactionTemplate transactions, Activity activity, int finalStatus) {
        Activity existing = activityDomainService.findByCreationRequestId(activity.getCreationRequestId());
        if (existing != null) {
            return existing;
        }
        try {
            transactions.executeWithoutResult(transaction -> activityDomainService.createActivity(activity, finalStatus));
            return activity;
        } catch (DuplicateKeyException conflict) {
            Activity concurrentActivity = activityDomainService.findByCreationRequestId(activity.getCreationRequestId());
            if (concurrentActivity == null) {
                throw conflict;
            }
            return concurrentActivity;
        }
    }

    private Map<Long, Integer> validateActivityCreation(ActivityCommandDTO request) {
        if (request == null || request.getRequestId() == null
                || !request.getRequestId().matches("[A-Za-z0-9._-]{1,64}")) {
            throw invalidActivity("创建活动需要有效的 requestId");
        }
        if (request.getActivityId() != null || request.getSpuId() == null || request.getSpuId() <= 0) {
            throw invalidActivity("创建活动需要有效的商品 ID，活动 ID 由系统分配");
        }
        validateActivityStatus(request.getStatus());
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw invalidActivity("至少配置一个参与活动的 SKU");
        }

        Map<Long, Integer> quotas = new TreeMap<>();
        for (ActivityItemCommandDTO item : request.getItems()) {
            validateNewActivityItem(item);
            if (quotas.putIfAbsent(item.getSkuId(), item.getTotalQuota()) != null) {
                throw invalidActivity("活动 SKU 重复 skuId=" + item.getSkuId());
            }
        }
        return quotas;
    }

    private String activityCreationFingerprint(Activity activity, int finalStatus, Map<Long, Integer> quotas) {
        StringBuilder configuration = new StringBuilder()
                .append(activity.getSpuId()).append('|')
                .append(activity.getStartTime()).append('|').append(activity.getEndTime()).append('|')
                .append(activity.getGroupSize()).append('|').append(finalStatus).append('|')
                .append(activity.getItems().size()).append('|');
        activity.getItems().stream().sorted(Comparator.comparing(ActivityItem::getSkuId)).forEach(item ->
                configuration.append(item.getSkuId()).append(':').append(item.getSeckillPrice()).append(':')
                        .append(quotas.get(item.getSkuId())).append('|'));
        configuration.append(activity.getName());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(configuration.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 不可用", error);
        }
    }

    private void validateActivityStatus(Integer status) {
        if (status != null && status != 0 && status != 1) {
            throw invalidActivity("活动状态只允许禁用或启用");
        }
    }

    private void validateNewActivityItem(ActivityItemCommandDTO item) {
        if (item == null || item.getSkuId() == null || item.getSkuId() <= 0
                || item.getTotalQuota() == null || item.getTotalQuota() <= 0) {
            throw invalidActivity("SKU ID 和活动总额度必须为正数");
        }
    }

    private AppException invalidActivity(String message) {
        return new AppException(ResponseCode.INVALID_PARAMETER.getCode(), message,
                ResponseCode.INVALID_PARAMETER.getCategory());
    }

    @Transactional
    public void updateActivity(ActivityCommandDTO request) {
        if (request == null || request.getActivityId() == null || request.getStatus() == null) {
            throw invalidActivity("更新活动需要活动 ID 和状态");
        }
        validateActivityStatus(request.getStatus());
        Activity activity = toActivity(request);
        publication.lockByActivity(request.getActivityId());
        activityDomainService.updateActivity(activity);
        if (request.getStatus() == 1) requireSaleableConfiguration(activity.getSpuId());
        publishProductChanged(activity.getSpuId(), "ACTIVITY_UPDATED");
    }

    @Transactional
    public void deleteActivity(IdCommandDTO request) {
        Long spuId = activityDomainService.deleteActivity(request.getId());
        publishProductChanged(spuId, "ACTIVITY_DELETED");
    }

    @Transactional
    public void createActivityItem(ActivityItemCommandDTO request) {
        validateNewActivityItem(request);
        if (request.getActivityId() == null || request.getSpuId() == null) {
            throw invalidActivity("新增活动 SKU 需要 activityId 和 spuId");
        }
        activityDomainService.createActivityItem(toActivityItem(request), request.getSpuId());
        inventoryStockProvider.initializeActivityQuotas(request.getActivityId(),
                Map.of(request.getSkuId(), request.getTotalQuota()));
        publishProductChanged(request.getSpuId(), "ACTIVITY_ITEM_CREATED");
    }

    @Transactional
    public void updateActivityItem(ActivityItemCommandDTO request) {
        if (request.getTotalQuota() != null) {
            throw invalidActivity("活动总额度只在新增活动 SKU 时配置");
        }
        Long spuId = activityDomainService.updateActivityItem(toActivityItem(request));
        publishProductChanged(spuId, "ACTIVITY_ITEM_UPDATED");
    }

    @Transactional
    public void deleteActivityItem(ActivityItemCommandDTO request) {
        publication.lockByActivity(request.getActivityId());
        Long spuId = activityDomainService.deleteActivityItem(request.getActivityId(), request.getSkuId());
        requireSaleableConfiguration(spuId);
        publishProductChanged(spuId, "ACTIVITY_ITEM_DELETED");
    }

    // 同一事务内看变更后的配置。可售性不依赖实时库存，售罄仍允许展示。
    private void requireSaleableConfiguration(Long spuId) {
        if (publication.publishedWithoutSku(spuId)) {
            throw new AppException(ResponseCode.PRODUCT_NOT_SALEABLE.getCode(),
                    "上架商品至少保留一个启用 SKU，请先下架或增加 SKU", ResponseCode.PRODUCT_NOT_SALEABLE.getCategory());
        }
        if (publication.enabledActivityWithoutSku(spuId)) {
            throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(),
                    "启用中的拼团活动至少保留一个已启用且配置有效活动价的 SKU，请先停用活动或增加明细",
                    ResponseCode.ACTIVITY_INVALID.getCategory());
        }
    }

    private void publishProductChanged(Long spuId, String changeType) {
        // 与配置变更、Outbox 同事务。消息只触发回源，版本随快照返回。
        publication.advanceIndexVersion(spuId);
        ProductChangedEvent event = ProductChangedEvent.builder()
                .spuId(spuId)
                .changeType(changeType)
                .build();
        // 配置可被连续修改，因此不设置逻辑 dedupKey；每次真实提交都必须触发一次重建。
        integrationMessagePublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                event, String.valueOf(spuId), null, String.valueOf(spuId));
        log.info("event=goods.configuration_change.staged spuId={} changeType={}", spuId, changeType);
    }

    private Spu toCreateSpu(CreateSpuCommandDTO request) {
        return Spu.builder()
                .name(request.getSpuName())
                .mainImage(request.getMainImage())
                .carouselImages(request.getCarouselImages())
                .detailImages(request.getDetailImages())
                .tags(request.getTags())
                .specKeys(toSpecKeys(request.getSpecKeys()))
                .build();
    }

    private Spu toUpdateSpu(UpdateSpuCommandDTO request) {
        return Spu.builder()
                .id(request.getSpuId())
                .name(request.getSpuName())
                .mainImage(request.getMainImage())
                .carouselImages(request.getCarouselImages())
                .detailImages(request.getDetailImages())
                .tags(request.getTags())
                .status(request.getStatus())
                .build();
    }

    private List<SpecKey> toSpecKeys(List<SpecKeyDefinitionDTO> specKeyDTOs) {
        if (specKeyDTOs == null) {
            return Collections.emptyList();
        }
        return specKeyDTOs.stream()
                .map(dto -> SpecKey.builder()
                        .specName(dto.getSpecName())
                        .imageEnabled(dto.getImageEnabled())
                        .sortOrder(dto.getSortOrder())
                        .values(toSpecValues(dto.getValues()))
                        .build())
                .collect(Collectors.toList());
    }

    private List<SpecValue> toSpecValues(List<SpecValueDefinitionDTO> specValueDTOs) {
        if (specValueDTOs == null) {
            return Collections.emptyList();
        }
        return specValueDTOs.stream()
                .map(dto -> SpecValue.builder()
                        .specValue(dto.getSpecValue())
                        .image(dto.getImage())
                        .sortOrder(dto.getSortOrder())
                        .build())
                .collect(Collectors.toList());
    }

    private Sku toCreateSku(CreateSkuCommandDTO request) {
        return Sku.builder()
                .spuId(request.getSpuId())
                .price(request.getPrice())
                .image(request.getImage())
                .status(request.getStatus())
                .build();
    }

    private Sku toUpdateSku(UpdateSkuCommandDTO request) {
        return Sku.builder()
                .id(request.getSkuId())
                .spuId(request.getSpuId())
                .price(request.getPrice())
                .image(request.getImage())
                .status(request.getStatus())
                .build();
    }

    private Activity toActivity(ActivityCommandDTO request) {
        Activity activity = Activity.builder()
                .id(request.getActivityId())
                .spuId(request.getSpuId())
                .status(request.getStatus())
                .build();
        activity.configure(request.getName(), request.getStartTime(), request.getEndTime(), request.getGroupSize());
        return activity;
    }

    private ActivityItem toActivityItem(ActivityItemCommandDTO request) {
        ActivityItem item = ActivityItem.builder()
                .activityId(request.getActivityId())
                .skuId(request.getSkuId())
                .build();
        item.changePrice(request.getSeckillPrice());
        return item;
    }

    private ProductDetailDTO assembleProductDetail(Long userId, Spu spu, Activity activity, long sales,
                                                   CompletableFuture<GroupBuyShopDetail> groupBuyFuture,
                                                   CompletableFuture<List<SaleableInventoryVO>> inventoryFuture,
                                                   CompletableFuture<List<AvailableCouponInfo>> couponFuture) {
        // 仅在 allOf 完成后调用；这些 join 只取已完成结果，不会阻塞线程。
        GroupBuyShopDetail groupBuyDetail = groupBuyFuture.join();
        Map<Long, SaleableInventoryVO> stockMap = new HashMap<>();
        boolean inventoryAvailable = true;
        try {
            List<SaleableInventoryVO> list = inventoryFuture.join();
            if (list != null) {
                for (SaleableInventoryVO v : list) {
                    stockMap.put(v.getSkuId(), v);
                }
            }
        } catch (Exception e) {
            inventoryAvailable = false;
            log.warn("event=goods.detail.inventory_unavailable spuId={} exceptionType={}",
                    spu.getId(), failureType(e));
        }

        List<AvailableCouponInfo> coupons = Collections.emptyList();
        boolean couponInfoAvailable = true;
        try {
            List<AvailableCouponInfo> queried = couponFuture.join();
            coupons = queried == null ? Collections.emptyList() : queried;
        } catch (Exception e) {
            // 券只影响个性化展示。Marketing 短暂不可用时保留商品详情，并显式告诉调用方本块已降级。
            couponInfoAvailable = false;
            log.warn("event=goods.detail.coupon_unavailable spuId={} userId={} exceptionType={}",
                    spu.getId(), userId, failureType(e));
        }
        return productDetails(spu, stockMap)
                .sales(sales)
                .activity(toActivityDTO(activity, stockMap))
                .activityStats(toActivityStatsDTO(groupBuyDetail))
                .topWaitingTeams(toWaitingTeamDTOs(
                        groupBuyDetail == null ? null : groupBuyDetail.getTopWaitingTeams()))
                .availableCoupons(toCouponDTOs(coupons))
                .inventoryAvailable(inventoryAvailable)
                .groupbuyStatsAvailable(groupBuyDetail != null)
                .couponInfoAvailable(couponInfoAvailable)
                .build();
    }

    private String failureType(Throwable error) {
        while (error instanceof CompletionException && error.getCause() != null) {
            error = error.getCause();
        }
        return error.getClass().getSimpleName();
    }

    private List<CouponInfoDTO> toCouponDTOs(List<AvailableCouponInfo> coupons) {
        if (coupons == null) {
            return Collections.emptyList();
        }
        return coupons.stream()
                .map(c -> CouponInfoDTO.builder()
                        .userCouponId(c.getUserCouponId())
                        .templateId(c.getTemplateId())
                        .spuId(c.getSpuId())
                        .discountAmount(c.getDiscountAmount())
                        .validUntil(c.getValidUntil())
                        .build())
                .collect(Collectors.toList());
    }

    private ActivityStatsDTO toActivityStatsDTO(GroupBuyShopDetail detail) {
        if (detail == null) {
            return null;
        }
        return ActivityStatsDTO.builder()
                .activityId(detail.getActivityId())
                .spuId(detail.getSpuId())
                .successTeamCount(detail.getSuccessTeamCount())
                .activeTeamCount(detail.getActiveTeamCount())
                .successMemberCount(detail.getSuccessMemberCount())
                .joinedMemberCount(detail.getJoinedMemberCount())
                .build();
    }

    private List<WaitingTeamDTO> toWaitingTeamDTOs(List<GroupBuyTeamBrief> teams) {
        if (teams == null) {
            return Collections.emptyList();
        }
        return teams.stream()
                .map(t -> WaitingTeamDTO.builder()
                        .teamId(t.getTeamId())
                        .activityId(t.getActivityId())
                        .leaderUserId(t.getLeaderUserId())
                        .targetCount(t.getTargetCount())
                        .lockedCount(t.getLockedCount())
                        .paidCount(t.getPaidCount())
                        .remainingCount(t.getRemainingCount())
                        .status(t.getStatus())
                        .expireTime(t.getExpireTime())
                        .build())
                .collect(Collectors.toList());
    }

    private List<SpecKeyDTO> toSpecKeyDTOs(List<SpecKey> specKeys) {
        if (specKeys == null) {
            return Collections.emptyList();
        }
        return specKeys.stream()
                .map(specKey -> SpecKeyDTO.builder()
                        .specKeyId(specKey.getId())
                        .specName(specKey.getSpecName())
                        .imageEnabled(specKey.getImageEnabled())
                        .sortOrder(specKey.getSortOrder())
                        .values(toSpecValueDTOs(specKey.getValues()))
                        .build())
                .collect(Collectors.toList());
    }

    private List<SpecValueDTO> toSpecValueDTOs(List<SpecValue> values) {
        if (values == null) {
            return Collections.emptyList();
        }
        return values.stream()
                .map(value -> SpecValueDTO.builder()
                        .specValueId(value.getId())
                        .specValue(value.getSpecValue())
                        .image(value.getImage())
                        .sortOrder(value.getSortOrder())
                        .build())
                .collect(Collectors.toList());
    }

    private List<SkuDTO> toSkuDTOs(List<Sku> skus, Map<Long, SaleableInventoryVO> stockMap) {
        if (skus == null) {
            return Collections.emptyList();
        }
        return skus.stream()
                .map(sku -> {
                    SaleableInventoryVO st = stockMap == null ? null : stockMap.get(sku.getId());
                    Integer available = st == null ? null : st.getAvailableStock();
                    return SkuDTO.builder()
                            .skuId(sku.getId())
                            .specs(sku.getSpecs() == null ? Collections.emptyList()
                                : sku.getSpecs().stream()
                                    .map(spec -> SkuSpecDTO.builder()
                                        .specKeyId(spec.getSpecKeyId())
                                        .specName(spec.getSpecName())
                                        .specValueId(spec.getSpecValueId())
                                        .specValue(spec.getSpecValue())
                                        .build())
                                    .collect(Collectors.toList()))
                            .price(sku.getPrice())
                            .image(sku.getImage())
                            .status(sku.getStatus())
                            .availableStock(available)
                            .stockStatus(available == null ? "UNKNOWN" : available > 0 ? "IN_STOCK" : "SOLD_OUT")
                            .build();
                })
                .collect(Collectors.toList());
    }

    private ActivityDTO toActivityDTO(Activity activity, Map<Long, SaleableInventoryVO> stockMap) {
        if (activity == null) {
            return null;
        }
        return ActivityDTO.builder()
                .activityId(activity.getId())
                .name(activity.getName())
                .startTime(activity.getStartTime())
                .endTime(activity.getEndTime())
                .groupSize(activity.getGroupSize())
                .status(activity.getStatus())
                .items(toActivityItemDTOs(activity.getItems(), stockMap))
                .build();
    }

    private List<ActivityItemDTO> toActivityItemDTOs(List<ActivityItem> items, Map<Long, SaleableInventoryVO> stockMap) {
        if (items == null) {
            return Collections.emptyList();
        }
        return items.stream()
                .map(item -> {
                    SaleableInventoryVO st = stockMap == null ? null : stockMap.get(item.getSkuId());
                    Integer quota = st == null ? null : st.getAvailableQuota();
                    return ActivityItemDTO.builder()
                            .skuId(item.getSkuId())
                            .seckillPrice(item.getSeckillPrice())
                            .availableQuota(quota)
                            .quotaStatus(quota == null ? "UNKNOWN" : quota > 0 ? "AVAILABLE" : "EXHAUSTED")
                            .build();
                })
                .collect(Collectors.toList());
    }

    /** 管理员直接查看配置，包含草稿，不查库存、团和个人券。 */
    @Transactional(readOnly = true)
    public ProductDetailDTO previewProduct(ProductDetailRequestDTO request) {
        if (request == null || request.getSpuId() == null || request.getSpuId() <= 0) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "需要有效的 SPU ID",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        return productDetails(productDomainService.requireSpu(request.getSpuId()), Map.of())
                .inventoryAvailable(false).groupbuyStatsAvailable(false).couponInfoAvailable(false).build();
    }

    private ProductDetailDTO.ProductDetailDTOBuilder productDetails(Spu spu, Map<Long, SaleableInventoryVO> stockMap) {
        return ProductDetailDTO.builder()
                .spuId(spu.getId())
                .spuName(spu.getName())
                .mainImage(spu.getMainImage())
                .carouselImages(spu.getCarouselImages())
                .detailImages(spu.getDetailImages())
                .tags(spu.getTags())
                .status(spu.getStatus())
                .specKeys(toSpecKeyDTOs(spu.getSpecKeys()))
                .skus(toSkuDTOs(spu.getSkus(), stockMap));
    }
}
