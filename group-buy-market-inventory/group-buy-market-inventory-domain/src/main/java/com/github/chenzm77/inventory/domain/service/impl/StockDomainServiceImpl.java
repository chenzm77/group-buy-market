package com.github.chenzm77.inventory.domain.service.impl;

import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.domain.service.StockDomainService;
import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.inventory.types.exception.AppException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;

@Service
public class StockDomainServiceImpl implements StockDomainService {

    @Resource
    private StockRepository stockRepository;

    @Resource
    private ActivityQuotaRepository activityQuotaRepository;

    @Resource
    private OrderInventoryRepository orderInventoryRepository;

    @Override
    public Stock getStock(Long skuId) {
        Stock stock = stockRepository.findBySkuId(skuId);
        if (stock == null) {
            throw new AppException(ResponseCode.STOCK_NOT_FOUND.getCode(), ResponseCode.STOCK_NOT_FOUND.getInfo());
        }
        return stock;
    }

    @Override
    public OrderInventory lockInventory(String requestId, Long skuId, Long activityId, Integer quantity) {
        // 1. requestId 幂等检查
        OrderInventory existing = orderInventoryRepository.findByRequestId(requestId);
        if (existing != null) {
            if (existing.isLockSuccess()) {
                return existing; // 幂等返回
            }
            throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "requestId=" + requestId + " 已存在且状态=" + existing.getStatus());
        }

        // 2. 创建 OrderInventory LOCK_PROCESSING
        OrderInventory oi = OrderInventory.builder()
                .requestId(requestId).skuId(skuId).activityId(activityId).quantity(quantity).build();
        oi.createLockProcessing();
        orderInventoryRepository.save(oi);

        // 3. CAS 锁 SKU 库存
        int updated = stockRepository.lockStock(skuId, quantity);
        if (updated != 1) {
            oi.failLock();
            orderInventoryRepository.updateStatusCas(oi.getId(),
                    Constants.OrderInventoryStatus.LOCK_PROCESSING, Constants.OrderInventoryStatus.FAILED);
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), ResponseCode.STOCK_INSUFFICIENT.getInfo());
        }

        // 4. 如果是拼团订单，CAS 锁活动限额
        if (activityId != null) {
            int quotaUpdated = activityQuotaRepository.lockQuota(activityId, skuId, quantity);
            if (quotaUpdated != 1) {
                // 回滚库存
                stockRepository.releaseStock(skuId, quantity);
                oi.failLock();
                orderInventoryRepository.updateStatusCas(oi.getId(),
                        Constants.OrderInventoryStatus.LOCK_PROCESSING, Constants.OrderInventoryStatus.FAILED);
                throw new AppException(ResponseCode.QUOTA_INSUFFICIENT.getCode(), ResponseCode.QUOTA_INSUFFICIENT.getInfo());
            }
        }

        return oi;
    }

    @Override
    public void bindOrderInventory(String requestId, Long orderId) {
        OrderInventory oi = orderInventoryRepository.findByRequestId(requestId);
        if (oi == null) {
            throw new AppException(ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                    "requestId=" + requestId + " 对应的订单库存记录不存在");
        }

        // 聚合根判断动作是否允许 + 幂等
        boolean changed = oi.bindOrder(orderId);
        if (!changed) {
            return; // 幂等
        }

        // CAS 持久化
        int updated = orderInventoryRepository.bindOrderCas(
                oi.getId(), orderId,
                Constants.OrderInventoryStatus.LOCK_PROCESSING,
                Constants.OrderInventoryStatus.LOCKED);
        if (updated != 1) {
            throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "绑定订单失败，id=" + oi.getId() + " status=" + oi.getStatus());
        }
    }

    @Override
    public void confirmInventory(Long orderId) {
        // 不信任外部传入的 skuId/activityId/quantity，从 OrderInventory 内部获取
        OrderInventory oi = orderInventoryRepository.findByOrderId(orderId);
        if (oi == null) {
            throw new AppException(ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                    "orderId=" + orderId + " 对应的订单库存记录不存在");
        }

        boolean changed = oi.confirmAfterPaid();
        if (!changed) {
            return; // 幂等
        }

        // stock: locked → sold
        int stockUpdated = stockRepository.confirmStock(oi.getSkuId(), oi.getQuantity());
        if (stockUpdated != 1) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "确认库存失败");
        }

        // activity quota: locked → used
        if (oi.getActivityId() != null) {
            activityQuotaRepository.confirmQuota(oi.getActivityId(), oi.getSkuId(), oi.getQuantity());
        }

        // CAS: LOCKED → CONFIRMED
        int cas = orderInventoryRepository.updateStatusCas(oi.getId(),
                Constants.OrderInventoryStatus.LOCKED, Constants.OrderInventoryStatus.CONFIRMED);
        if (cas != 1) {
            throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "confirmInventory CAS 失败 orderId=" + orderId + " status=" + oi.getStatus());
        }
    }

    @Override
    public void releaseInventory(Long orderId) {
        OrderInventory oi = orderInventoryRepository.findByOrderId(orderId);
        if (oi == null) {
            return; // 找不到记录，幂等忽略
        }

        boolean changed = oi.releaseAfterOrderClosed();
        if (!changed) {
            return; // 幂等
        }

        // stock: locked → available
        int stockUpdated = stockRepository.releaseStock(oi.getSkuId(), oi.getQuantity());
        if (stockUpdated != 1) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "释放库存失败");
        }

        // activity quota: locked → available
        if (oi.getActivityId() != null) {
            activityQuotaRepository.releaseQuota(oi.getActivityId(), oi.getSkuId(), oi.getQuantity());
        }

        // CAS: LOCKED → RELEASED
        int cas = orderInventoryRepository.updateStatusCas(oi.getId(),
                Constants.OrderInventoryStatus.LOCKED, Constants.OrderInventoryStatus.RELEASED);
        if (cas != 1) {
            throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "releaseInventory CAS 失败 orderId=" + orderId + " status=" + oi.getStatus());
        }
    }

    @Override
    public void refundInventory(String refundId, Long orderId) {
        OrderInventory oi = orderInventoryRepository.findByOrderId(orderId);
        if (oi == null) {
            throw new AppException(ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                    "orderId=" + orderId + " 对应的订单库存记录不存在");
        }

        boolean changed = oi.refundAfterRefundSuccess(refundId);
        if (!changed) {
            return; // 幂等
        }

        // stock: sold → available
        int stockUpdated = stockRepository.refundStock(oi.getSkuId(), oi.getQuantity());
        if (stockUpdated != 1) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "退回库存失败");
        }

        // activity quota: used → available
        if (oi.getActivityId() != null) {
            activityQuotaRepository.refundQuota(oi.getActivityId(), oi.getSkuId(), oi.getQuantity());
        }

        // CAS: CONFIRMED → REFUNDED
        int cas = orderInventoryRepository.updateStatusCas(oi.getId(),
                Constants.OrderInventoryStatus.CONFIRMED, Constants.OrderInventoryStatus.REFUNDED);
        if (cas != 1) {
            throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "refundInventory CAS 失败 orderId=" + orderId + " status=" + oi.getStatus());
        }
    }

    @Override
    public void cancelReservation(String requestId, String reason) {
        OrderInventory oi = orderInventoryRepository.findByRequestId(requestId);
        if (oi == null) {
            return; // 找不到记录，幂等忽略
        }
        // LOCK_PROCESSING → COMPENSATED（主动立即撤销）
        boolean changed = oi.cancelReservation();
        if (changed) {
            int stockUpdated = stockRepository.releaseStock(oi.getSkuId(), oi.getQuantity());
            if (stockUpdated != 1) {
                throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "撤销预留释放库存失败");
            }
            if (oi.getActivityId() != null) {
                activityQuotaRepository.releaseQuota(oi.getActivityId(), oi.getSkuId(), oi.getQuantity());
            }
            int cas = orderInventoryRepository.updateStatusCas(oi.getId(),
                    Constants.OrderInventoryStatus.LOCK_PROCESSING,
                    Constants.OrderInventoryStatus.COMPENSATED);
            if (cas != 1) {
                throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                        "cancelReservation CAS 失败 requestId=" + requestId + " status=" + oi.getStatus());
            }
            return;
        }
        // 已绑定 LOCKED：订单创建失败允许 LOCKED→RELEASED
        if (oi.isLocked() && oi.getOrderId() != null) {
            releaseInventory(oi.getOrderId());
        }
    }

    @Override
    public OrderInventory getOrderInventory(String requestId) {
        return orderInventoryRepository.findByRequestId(requestId);
    }

    @Override
    public int compensateGhostLocks(long timeoutSeconds) {
        List<OrderInventory> ghostList = orderInventoryRepository.findLockProcessingTimeout(timeoutSeconds);
        int count = 0;
        for (OrderInventory oi : ghostList) {
            boolean changed = oi.compensateGhostLock(timeoutSeconds);
            if (!changed) {
                continue;
            }

            int stockUpdated = stockRepository.releaseStock(oi.getSkuId(), oi.getQuantity());
            if (stockUpdated != 1) {
                continue;
            }
            if (oi.getActivityId() != null) {
                int quotaUpdated = activityQuotaRepository.releaseQuota(
                        oi.getActivityId(), oi.getSkuId(), oi.getQuantity());
                if (quotaUpdated != 1) {
                    continue;
                }
            }

            int cas = orderInventoryRepository.updateStatusCas(oi.getId(),
                    Constants.OrderInventoryStatus.LOCK_PROCESSING,
                    Constants.OrderInventoryStatus.COMPENSATED);
            if (cas == 1) {
                count++;
            }
        }
        return count;
    }
}
