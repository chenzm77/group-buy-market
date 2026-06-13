package com.github.chenzm77.inventory.domain.stock.model.aggregate;

import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.inventory.types.exception.AppException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Stock implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long skuId;
    private Integer totalStock;
    private Integer availableStock;
    private Integer lockedStock;
    private Integer soldStock;
    private Long createTime;
    private Long updateTime;

    public void create() {
        long now = Instant.now().getEpochSecond();
        this.createTime = now;
        this.updateTime = now;
        this.availableStock = totalStock == null ? 0 : totalStock;
        this.lockedStock = 0;
        this.soldStock = 0;
    }

    public void lock(Integer quantity) {
        if (quantity == null || quantity <= 0) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "扣减数量非法");
        }
        if (this.availableStock < quantity) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), ResponseCode.STOCK_INSUFFICIENT.getInfo());
        }
        this.availableStock -= quantity;
        this.lockedStock += quantity;
    }

    public void confirm(Integer quantity) {
        if (this.lockedStock < quantity) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "已锁库存不足");
        }
        this.lockedStock -= quantity;
        this.soldStock += quantity;
    }

    public void release(Integer quantity) {
        if (this.lockedStock < quantity) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "已锁库存不足");
        }
        this.lockedStock -= quantity;
        this.availableStock += quantity;
    }

    public void refund(Integer quantity) {
        if (this.soldStock < quantity) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "已售库存不足");
        }
        this.soldStock -= quantity;
        this.availableStock += quantity;
    }
}
