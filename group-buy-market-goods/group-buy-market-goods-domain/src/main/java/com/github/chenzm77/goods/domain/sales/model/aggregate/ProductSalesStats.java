package com.github.chenzm77.goods.domain.sales.model.aggregate;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

/** v2.1：SPU 销量投影（读模型，只读展示；运营不可写） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSalesStats implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Long effectiveSaleQuantity;
    private Long refundedQuantity;
    private Long version;
    private Long updateTime;

    public void init(Long spuId) {
        this.spuId = spuId;
        this.effectiveSaleQuantity = 0L;
        this.refundedQuantity = 0L;
        this.version = 0L;
        this.updateTime = Instant.now().getEpochSecond();
    }

    /** 订单进入 WAIT_SHIP：effective += quantity，version+1 */
    public void applyReadyToShip(Integer quantity) {
        this.effectiveSaleQuantity = (this.effectiveSaleQuantity == null ? 0L : this.effectiveSaleQuantity) + quantity;
        this.version = (this.version == null ? 0L : this.version) + 1;
        this.updateTime = Instant.now().getEpochSecond();
    }

    /** 订单退款成功：refunded += quantity（不减少 effective），version+1 */
    public void applyRefunded(Integer quantity) {
        this.refundedQuantity = (this.refundedQuantity == null ? 0L : this.refundedQuantity) + quantity;
        this.version = (this.version == null ? 0L : this.version) + 1;
        this.updateTime = Instant.now().getEpochSecond();
    }

    public Long net() {
        long effective = this.effectiveSaleQuantity == null ? 0L : this.effectiveSaleQuantity;
        long refunded = this.refundedQuantity == null ? 0L : this.refundedQuantity;
        return Math.max(0, effective - refunded);
    }
}
