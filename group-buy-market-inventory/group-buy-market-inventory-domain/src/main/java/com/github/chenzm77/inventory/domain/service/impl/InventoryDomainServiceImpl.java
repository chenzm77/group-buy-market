package com.github.chenzm77.inventory.domain.service.impl;

import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveCommand;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveItem;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveResult;
import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.SaleableInventoryView;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.StockWithQuotaView;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryItemRepository;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.service.InventoryDomainService;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Inventory 限界上下文跨聚合领域服务实现。
 * 承载 OrderInventory + Stock + ActivityQuota 的 TCC 编排；事务边界随编排下沉至此。
 * 业务逻辑与重构前 Application 层逐行等价，仅入参从 api DTO 改为领域 Command、返回领域对象/视图。
 */
@Service
public class InventoryDomainServiceImpl implements InventoryDomainService {

    @Resource
    private OrderInventoryRepository orderInventoryRepository;

    @Resource
    private OrderInventoryItemRepository orderInventoryItemRepository;

    @Resource
    private StockRepository stockRepository;

    @Resource
    private ActivityQuotaRepository activityQuotaRepository;

    @Override
    public Stock getStock(Long skuId) {
        Stock stock = stockRepository.findBySkuId(skuId);
        if (stock == null) {
            throw new AppException(
                    ResponseCode.STOCK_NOT_FOUND.getCode(),
                    ResponseCode.STOCK_NOT_FOUND.getInfo(),
                    ResponseCode.STOCK_NOT_FOUND.getCategory());
        }
        return stock;
    }

    @Override
    @Transactional
    public Stock setSkuStock(Long skuId, Integer totalStock) {
        if (skuId == null || skuId <= 0 || totalStock == null || totalStock < 0) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "SKU ID 必须为正数，库存总量不能为负数",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        stockRepository.setTotalStock(skuId, totalStock, java.time.Instant.now().getEpochSecond());
        Stock stock = getStock(skuId);
        if (totalStock < (long) stock.getLockedStock() + stock.getSoldStock()) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "库存总量不能小于已锁定和已售数量之和",
                    ResponseCode.STOCK_INSUFFICIENT.getCategory());
        }
        return stock;
    }

    @Override
    public List<SaleableInventoryView> batchQuerySaleableInventory(List<Long> skuIds, Long activityId) {
        if (skuIds == null || skuIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        List<Stock> stocks = stockRepository.findBySkuIds(skuIds);
        Map<Long, Stock> stockMap = stocks.stream()
                .collect(Collectors.toMap(Stock::getSkuId, s -> s));
        java.util.Map<Long, ActivityQuota> quotaMap;
        if (activityId != null) {
            quotaMap = activityQuotaRepository.findByActivityIdAndSkuIds(activityId, skuIds).stream()
                    .collect(Collectors.toMap(ActivityQuota::getSkuId, q -> q));
        } else {
            quotaMap = java.util.Collections.emptyMap();
        }
        return skuIds.stream().map(skuId -> {
            Stock st = stockMap.get(skuId);
            ActivityQuota q = quotaMap.get(skuId);
            return SaleableInventoryView.builder()
                    .skuId(skuId)
                    .availableStock(st != null ? st.getAvailableStock() : null)
                    .lockedStock(st != null ? st.getLockedStock() : null)
                    .soldStock(st != null ? st.getSoldStock() : null)
                    .activityId(activityId)
                    .availableQuota(q != null ? q.getAvailableQuota() : null)
                    .lockedQuota(q != null ? q.getLockedQuota() : null)
                    .usedQuota(q != null ? q.getUsedQuota() : null)
                    .build();
        }).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas) {
        if (activityId == null || activityId <= 0 || quotas == null || quotas.isEmpty()
                || quotas.entrySet().stream().anyMatch(entry -> entry.getKey() == null || entry.getKey() <= 0
                        || entry.getValue() == null || entry.getValue() <= 0)) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(),
                    "活动 ID、SKU ID 和活动总额度必须为正数", ResponseCode.INVALID_PARAMETER.getCategory());
        }

        long now = java.time.Instant.now().getEpochSecond();
        List<Long> skuIds = quotas.keySet().stream().sorted().toList();
        for (Long skuId : skuIds) {
            int totalQuota = quotas.get(skuId);
            activityQuotaRepository.saveIfAbsent(ActivityQuota.builder()
                    .activityId(activityId).skuId(skuId)
                    .totalQuota(totalQuota).availableQuota(totalQuota).lockedQuota(0).usedQuota(0)
                    .createTime(now).updateTime(now).build());
        }
        Map<Long, Integer> savedTotals = activityQuotaRepository.findByActivityIdAndSkuIds(activityId, skuIds)
                .stream().collect(Collectors.toMap(ActivityQuota::getSkuId, ActivityQuota::getTotalQuota));
        for (Long skuId : skuIds) {
            if (!Objects.equals(savedTotals.get(skuId), quotas.get(skuId))) {
                throw new AppException(ResponseCode.BIZ_KEY_DUPLICATE.getCode(),
                        "SKU 活动额度与本次初始化不一致 skuId=" + skuId,
                        ResponseCode.BIZ_KEY_DUPLICATE.getCategory());
            }
        }
    }

    @Override
    public StockWithQuotaView queryStockWithQuota(Long skuId, Long activityId) {
        Stock stock = getStock(skuId);
        StockWithQuotaView.StockWithQuotaViewBuilder builder = StockWithQuotaView.builder()
                .skuId(stock.getSkuId())
                .totalStock(stock.getTotalStock())
                .availableStock(stock.getAvailableStock())
                .lockedStock(stock.getLockedStock())
                .soldStock(stock.getSoldStock());

        if (activityId != null) {
            ActivityQuota quota = activityQuotaRepository.findByActivityIdAndSkuId(activityId, skuId);
            if (quota != null) {
                builder.activityId(quota.getActivityId())
                        .totalQuota(quota.getTotalQuota())
                        .availableQuota(quota.getAvailableQuota())
                        .lockedQuota(quota.getLockedQuota())
                        .usedQuota(quota.getUsedQuota());
            }
        }
        return builder.build();
    }

    @Override
    public OrderInventory queryOrderInventoryReservation(Long orderId) {
        return orderInventoryRepository.findByOrderId(orderId);
    }

    @Override
    public List<OrderInventory> findReservedForReconcile(long beforeSeconds, int limit) {
        return orderInventoryRepository.findReservedForReconcile(beforeSeconds, limit);
    }

    // ===================== TCC 创建链路（orderId 幂等；Confirm/Cancel 走 MQ 决策事件） =====================

    /** 按 orderId 原子预留多 SKU 库存；RESERVED/ORDER_CONFIRMED/SOLD 同 fingerprint 幂等，不同冲突 */
    @Transactional
    @Override
    public TryReserveResult tryReserveOrderInventory(TryReserveCommand command) {
        if (command == null || command.getOrderId() == null || command.getItems() == null || command.getItems().isEmpty()) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "orderId 与 items 必填",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        List<TryReserveItem> items = normalizeItems(command.getItems());
        String fingerprint = inventoryFingerprint(command.getSpuId(), command.getActivityId(), items);

        OrderInventory existing = orderInventoryRepository.findByOrderIdForUpdate(command.getOrderId());
        if (existing != null) {
            if (existing.isCreationCancelled()) {
                throw new AppException(
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                        "订单创建已取消（墓碑），拒绝迟到 Try orderId=" + command.getOrderId(),
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
            }
            if (!Objects.equals(existing.getResourceFingerprint(), fingerprint)) {
                throw new AppException(
                        ResponseCode.INVENTORY_RESERVATION_CONFLICT.getCode(),
                        "同一 orderId 不同 fingerprint orderId=" + command.getOrderId(),
                        ResponseCode.INVENTORY_RESERVATION_CONFLICT.getCategory());
            }
            if (!existing.isReserved() && !existing.isOrderConfirmed() && !existing.isSold()) {
                throw new AppException(
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                        "库存资源已进入不可重试状态 " + existing.getStatus()
                                + " orderId=" + command.getOrderId(),
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
            }
            return TryReserveResult.builder()
                    .orderId(command.getOrderId()).status(existing.getStatus()).build();
        }

        // 无记录：插 RESERVED 总表；唯一键冲突后重新加锁读取分类
        OrderInventory oi = OrderInventory.builder()
                .orderId(command.getOrderId()).build();
        oi.reserveAsNew(command.getOrderId(), command.getSpuId(), command.getActivityId(), fingerprint);
        try {
            orderInventoryRepository.save(oi);
        } catch (DuplicateKeyException unique) {
            OrderInventory winner = orderInventoryRepository.findByOrderIdForUpdate(command.getOrderId());
            if (winner != null && Objects.equals(winner.getResourceFingerprint(), fingerprint)
                    && (winner.isReserved() || winner.isOrderConfirmed() || winner.isSold())) {
                return TryReserveResult.builder()
                        .orderId(command.getOrderId()).status(winner.getStatus()).build();
            }
            throw new AppException(
                    ResponseCode.INVENTORY_RESERVATION_CONFLICT.getCode(),
                    "orderId 预留并发冲突 orderId=" + command.getOrderId(),
                    ResponseCode.INVENTORY_RESERVATION_CONFLICT.getCategory());
        }

        // 按 skuId 升序逐条 CAS lockStock；activityId 非空时逐项 CAS lockQuota；任一失败整体回滚
        for (TryReserveItem item : items) {
            int stockUpdated = stockRepository.lockStock(item.getSkuId(), item.getQuantity());
            if (stockUpdated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        ResponseCode.STOCK_INSUFFICIENT.getInfo() + " skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (command.getActivityId() != null) {
                int quotaUpdated = activityQuotaRepository.lockQuota(command.getActivityId(), item.getSkuId(), item.getQuantity());
                if (quotaUpdated != 1) {
                    throw new AppException(
                            ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                            ResponseCode.QUOTA_INSUFFICIENT.getInfo() + " skuId=" + item.getSkuId(),
                            ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                }
            }
        }

        // 批量插明细
        for (TryReserveItem item : items) {
            OrderInventoryItem oiItem = OrderInventoryItem.builder()
                    .orderInventoryId(oi.getOrderId()).skuId(item.getSkuId()).quantity(item.getQuantity()).build();
            orderInventoryItemRepository.save(oiItem);
        }

        return TryReserveResult.builder()
                .orderId(command.getOrderId()).status(Constants.OrderInventoryStatus.RESERVED).build();
    }

    /** 创建 Confirm：RESERVED -> ORDER_CONFIRMED（只改参与状态，不改库存计数） */
    @Transactional
    @Override
    public void confirmOrderCreation(Long orderId) {
        OrderInventory oi = requireReserved(orderId, true);
        if (!oi.markCreationConfirmed()) {
            return; // 幂等或后继 no-op
        }
        int updated = orderInventoryRepository.updateStatusCasVersion(oi.getOrderId(),
                Constants.OrderInventoryStatus.RESERVED, Constants.OrderInventoryStatus.ORDER_CONFIRMED,
                oi.getVersion());
        if (updated != 1) {
            OrderInventory latest = orderInventoryRepository.findByOrderId(orderId);
            if (latest != null && (latest.isOrderConfirmed() || latest.isSold()
                    || latest.isReleased() || latest.isRefunded())) {
                return; // 后继状态已到达，no-op
            }
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "创建 Confirm CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** 创建 Cancel：无记录插墓碑；RESERVED 释放资源并 CAS 到 CREATION_CANCELLED；后继状态协议冲突 */
    @Transactional
    @Override
    public void cancelOrderCreation(Long orderId) {
        OrderInventory oi = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (oi == null) {
            // 无记录：插 CREATION_CANCELLED 墓碑，无明细
            OrderInventory tombstone = OrderInventory.createCancelledTombstone(
                    orderId, "ORDER_CREATION_ABORTED");
            try {
                orderInventoryRepository.save(tombstone);
            } catch (DuplicateKeyException duplicate) {
                // 并发：重读分类
                OrderInventory winner = orderInventoryRepository.findByOrderIdForUpdate(orderId);
                if (winner != null && !winner.isCreationCancelled()) {
                    throw new AppException(
                            ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                            "创建 Cancel 遇到并发非墓碑状态 orderId=" + orderId,
                            ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
                }
            }
            return;
        }
        if (oi.isCreationCancelled()) {
            return; // 幂等
        }
        if (oi.isOrderConfirmed() || oi.isSold() || oi.isReleased() || oi.isRefunded()) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "订单已确认/售出/释放/退款，不能按创建失败释放 orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        if (!oi.isReserved()) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "只有 RESERVED 可创建 Cancel orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
        // 释放全部明细：locked -> available（SKU + 活动额度）
        releaseReservedResources(oi);
        int updated = orderInventoryRepository.updateStatusCasVersion(oi.getOrderId(),
                Constants.OrderInventoryStatus.RESERVED, Constants.OrderInventoryStatus.CREATION_CANCELLED,
                oi.getVersion());
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "创建 Cancel CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** ConfirmInventory：RESERVED/ORDER_CONFIRMED -> SOLD（locked -> sold） */
    @Transactional
    @Override
    public void markOrderInventorySold(Long orderId) {
        OrderInventory oi = requireByOrderId(orderId);
        String fromStatus = oi.getStatus();
        if (!oi.markOrderSold()) {
            return; // 幂等
        }
        for (OrderInventoryItem item : loadItems(oi)) {
            int updated = stockRepository.confirmStock(item.getSkuId(), item.getQuantity());
            if (updated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        "卖出库存失败 skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (oi.getActivityId() != null) {
                int quotaUpdated = activityQuotaRepository.confirmQuota(
                        oi.getActivityId(), item.getSkuId(), item.getQuantity());
                if (quotaUpdated != 1) {
                    throw new AppException(
                            ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                            "确认活动额度失败 skuId=" + item.getSkuId(),
                            ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                }
            }
        }
        int updated = orderInventoryRepository.updateStatusCasVersion(oi.getOrderId(),
                fromStatus, Constants.OrderInventoryStatus.SOLD, oi.getVersion());
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "卖出库存 CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** ReleaseInventory：RESERVED/ORDER_CONFIRMED -> RELEASED（locked -> available） */
    @Transactional
    @Override
    public void releaseOrderInventory(Long orderId, String reason) {
        OrderInventory oi = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (oi == null) {
            return; // 找不到记录，幂等忽略
        }
        if (oi.isReleased()) {
            return; // 幂等
        }
        if (oi.isSold() || oi.isRefunded() || oi.isCreationCancelled()) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "SOLD/REFUNDED/CREATION_CANCELLED 不能按释放处理 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
        String fromStatus = oi.getStatus();
        if (!oi.release(reason)) {
            return;
        }
        releaseReservedResources(oi);
        int updated = orderInventoryRepository.updateStatusCasVersion(oi.getOrderId(),
                fromStatus, Constants.OrderInventoryStatus.RELEASED, oi.getVersion());
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "释放库存 CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** RefundInventory：SOLD/RESERVED/ORDER_CONFIRMED -> REFUNDED（sold/locked -> available） */
    @Transactional
    @Override
    public void refundOrderInventory(String refundId, Long orderId) {
        OrderInventory oi = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (oi == null) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                    "orderId=" + orderId + " 对应的订单库存记录不存在",
                    ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCategory());
        }
        if (oi.isRefunded()) {
            if (Objects.equals(oi.getRefundId(), refundId)) {
                return; // 幂等
            }
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "已退款，重复退款 refundId 不一致 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
        boolean sold = oi.isSold();
        String fromStatus = oi.getStatus();
        if (!oi.refund(refundId)) {
            return;
        }
        for (OrderInventoryItem item : loadItems(oi)) {
            int updated = sold ? stockRepository.refundStock(item.getSkuId(), item.getQuantity())
                    : stockRepository.releaseStock(item.getSkuId(), item.getQuantity());
            if (updated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        "退回库存失败 skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (oi.getActivityId() != null) {
                if (sold) {
                    int quotaUpdated = activityQuotaRepository.refundQuota(
                            oi.getActivityId(), item.getSkuId(), item.getQuantity());
                    if (quotaUpdated != 1) {
                        throw new AppException(
                                ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                                "退款活动额度失败 skuId=" + item.getSkuId(),
                                ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                    }
                } else {
                    int quotaUpdated = activityQuotaRepository.releaseQuota(
                            oi.getActivityId(), item.getSkuId(), item.getQuantity());
                    if (quotaUpdated != 1) {
                        throw new AppException(
                                ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                                "释放活动额度失败 skuId=" + item.getSkuId(),
                                ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                    }
                }
            }
        }
        int updated = orderInventoryRepository.updateStatusCasVersion(oi.getOrderId(),
                fromStatus, Constants.OrderInventoryStatus.REFUNDED, oi.getVersion());
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "退款库存 CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    // ===================== 内部工具 =====================

    private OrderInventory requireReserved(Long orderId, boolean throwIfMissing) {
        OrderInventory oi = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (oi == null) {
            if (throwIfMissing) {
                throw new AppException(
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                        "无订单库存参与记录，创建决策协议错误 orderId=" + orderId,
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
            }
            return null;
        }
        return oi;
    }

    private OrderInventory requireByOrderId(Long orderId) {
        OrderInventory oi = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (oi == null) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                    "orderId=" + orderId + " 对应的订单库存记录不存在",
                    ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCategory());
        }
        return oi;
    }

    private List<OrderInventoryItem> loadItems(OrderInventory oi) {
        if (oi.getItems() != null && !oi.getItems().isEmpty()) {
            return oi.getItems();
        }
        List<OrderInventoryItem> items = orderInventoryItemRepository.findByOrderInventoryId(oi.getOrderId());
        oi.setItems(items);
        return items;
    }

    private void releaseReservedResources(OrderInventory oi) {
        for (OrderInventoryItem item : loadItems(oi)) {
            int stockUpdated = stockRepository.releaseStock(item.getSkuId(), item.getQuantity());
            if (stockUpdated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        "释放库存失败 skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (oi.getActivityId() != null) {
                int quotaUpdated = activityQuotaRepository.releaseQuota(
                        oi.getActivityId(), item.getSkuId(), item.getQuantity());
                if (quotaUpdated != 1) {
                    throw new AppException(
                            ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                            "释放活动额度失败 skuId=" + item.getSkuId(),
                            ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                }
            }
        }
    }

    private List<TryReserveItem> normalizeItems(List<TryReserveItem> raw) {
        Map<Long, Integer> merged = new java.util.HashMap<>();
        for (TryReserveItem item : raw) {
            if (item == null || item.getSkuId() == null || item.getQuantity() == null
                    || item.getQuantity() <= 0) {
                throw new AppException(
                        ResponseCode.INVALID_PARAMETER.getCode(),
                        "skuId/数量非法",
                        ResponseCode.INVALID_PARAMETER.getCategory());
            }
            int current = merged.getOrDefault(item.getSkuId(), 0);
            long sum = (long) current + item.getQuantity();
            if (sum > Integer.MAX_VALUE) {
                throw new AppException(
                        ResponseCode.INVALID_PARAMETER.getCode(),
                        "数量溢出",
                        ResponseCode.INVALID_PARAMETER.getCategory());
            }
            merged.put(item.getSkuId(), (int) sum);
        }
        List<TryReserveItem> items = new ArrayList<>();
        merged.forEach((skuId, qty) -> {
            items.add(TryReserveItem.builder().skuId(skuId).quantity(qty).build());
        });
        items.sort(Comparator.comparing(TryReserveItem::getSkuId));
        return items;
    }

    private String inventoryFingerprint(Long spuId, Long activityId, List<TryReserveItem> items) {
        String itemsPart = items.stream()
                .map(i -> i.getSkuId() + ":" + i.getQuantity())
                .collect(Collectors.joining(","));
        String canonical = "v1|spuId=" + spuId + "|activityId=" + activityId
                + "|items=" + itemsPart;
        return sha256(canonical);
    }

    private String sha256(String canonical) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                result.append(String.format("%02x", value));
            }
            return result.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
