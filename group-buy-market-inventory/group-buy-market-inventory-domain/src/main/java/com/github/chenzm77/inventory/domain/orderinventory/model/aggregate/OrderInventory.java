package com.github.chenzm77.inventory.domain.orderinventory.model.aggregate;

import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.inventory.types.exception.AppException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

/**
 * v2.0：订单库存状态聚合根（充血模型）。
 * 替代 InventoryDeduction + StockLog 主流程职责。
 * 方法名表达业务动作，内部封装幂等/状态校验/状态流转。
 *
 * @return true 表示本次发生真实状态变化，DomainService 需继续执行库存操作和持久化
 * @return false 幂等命中，DomainService 可直接返回/跳过
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderInventory implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String requestId;
    private Long orderId;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
    private String status;
    private Long createTime;
    private Long updateTime;

    // ===== 初始创建 =====

    public void createLockProcessing() {
        long now = now();
        this.createTime = now;
        this.updateTime = now;
        this.status = Constants.OrderInventoryStatus.LOCK_PROCESSING;
    }

    // ===== 业务动作方法（返回 boolean 表示是否真实变化） =====

    /**
     * 订单创建成功后绑定 orderId。
     * LOCK_PROCESSING → LOCKED
     */
    public boolean bindOrder(Long orderId) {
        if (orderId == null) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "orderId不能为空");
        }
        if (isLocked()) {
            if (orderId.equals(this.orderId)) {
                return false; // 幂等
            }
            throw invalidStatus("订单库存记录已绑定其他订单, 当前orderId=" + this.orderId + " 请求orderId=" + orderId);
        }
        if (!isLockProcessing()) {
            throw invalidStatus("只有LOCK_PROCESSING状态才能绑定订单");
        }
        this.orderId = orderId;
        this.status = Constants.OrderInventoryStatus.LOCKED;
        this.updateTime = now();
        return true;
    }

    /**
     * 支付成功后确认库存。
     * LOCKED → CONFIRMED
     */
    public boolean confirmAfterPaid() {
        if (isConfirmed()) {
            return false; // 幂等
        }
        if (!isLocked()) {
            throw invalidStatus("只有LOCKED状态才能确认库存");
        }
        this.status = Constants.OrderInventoryStatus.CONFIRMED;
        this.updateTime = now();
        return true;
    }

    /**
     * 订单取消/超时后释放库存。
     * LOCKED → RELEASED
     */
    public boolean releaseAfterOrderClosed() {
        if (isReleased()) {
            return false; // 幂等
        }
        if (isConfirmed()) {
            throw invalidStatus("已确认库存不能释放，应走退款流程");
        }
        if (!isLocked()) {
            throw invalidStatus("只有LOCKED状态才能释放库存");
        }
        this.status = Constants.OrderInventoryStatus.RELEASED;
        this.updateTime = now();
        return true;
    }

    /**
     * 退款成功后退回库存。
     * CONFIRMED → REFUNDED
     */
    public boolean refundAfterRefundSuccess(String refundId) {
        if (refundId == null || refundId.trim().isEmpty()) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "refundId不能为空");
        }
        if (isRefunded()) {
            return false; // 幂等
        }
        if (!isConfirmed()) {
            throw invalidStatus("只有CONFIRMED状态才能退回库存");
        }
        this.status = Constants.OrderInventoryStatus.REFUNDED;
        this.updateTime = now();
        return true;
    }

    /**
     * 主动撤销预留（订单创建失败/补偿）：
     * LOCK_PROCESSING → COMPENSATED，立即生效不要求超时。
     */
    public boolean cancelReservation() {
        if (isCompensated()) {
            return false; // 幂等
        }
        if (!isLockProcessing()) {
            return false;
        }
        this.status = Constants.OrderInventoryStatus.COMPENSATED;
        this.updateTime = now();
        return true;
    }

    /**
     * 幽灵锁单补偿。
     * LOCK_PROCESSING（超时）→ COMPENSATED
     */
    public boolean compensateGhostLock(long timeoutSeconds) {
        if (isCompensated()) {
            return false; // 幂等
        }
        if (!isLockProcessing()) {
            return false; // 非 LOCK_PROCESSING 不处理
        }
        if (!isLockProcessingExpired(timeoutSeconds)) {
            return false; // 未超时
        }
        this.status = Constants.OrderInventoryStatus.COMPENSATED;
        this.updateTime = now();
        return true;
    }

    /**
     * 锁库存失败。
     * LOCK_PROCESSING → FAILED
     */
    public boolean failLock() {
        if (isFailed()) {
            return false; // 幂等
        }
        if (!isLockProcessing()) {
            throw invalidStatus("只有LOCK_PROCESSING状态才能标记锁库存失败");
        }
        this.status = Constants.OrderInventoryStatus.FAILED;
        this.updateTime = now();
        return true;
    }

    // ===== 状态查询 =====

    public boolean isLockProcessing() {
        return Constants.OrderInventoryStatus.LOCK_PROCESSING.equals(this.status);
    }

    public boolean isLocked() {
        return Constants.OrderInventoryStatus.LOCKED.equals(this.status);
    }

    public boolean isConfirmed() {
        return Constants.OrderInventoryStatus.CONFIRMED.equals(this.status);
    }

    public boolean isReleased() {
        return Constants.OrderInventoryStatus.RELEASED.equals(this.status);
    }

    public boolean isRefunded() {
        return Constants.OrderInventoryStatus.REFUNDED.equals(this.status);
    }

    public boolean isCompensated() {
        return Constants.OrderInventoryStatus.COMPENSATED.equals(this.status);
    }

    public boolean isFailed() {
        return Constants.OrderInventoryStatus.FAILED.equals(this.status);
    }

    /** 锁库存成功：LOCK_PROCESSING / LOCKED / CONFIRMED 都表示锁库存已成功 */
    public boolean isLockSuccess() {
        return isLockProcessing() || isLocked() || isConfirmed();
    }

    public boolean isLockProcessingExpired(long timeoutSeconds) {
        if (!isLockProcessing() || this.createTime == null) {
            return false;
        }
        return now() - this.createTime > timeoutSeconds;
    }

    // ===== 内部工具 =====

    private AppException invalidStatus(String message) {
        return new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                message + "，当前状态=" + this.status);
    }

    private long now() {
        return Instant.now().getEpochSecond();
    }
}
