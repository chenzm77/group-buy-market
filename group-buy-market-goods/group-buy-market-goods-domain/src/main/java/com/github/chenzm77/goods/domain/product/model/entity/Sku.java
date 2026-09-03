package com.github.chenzm77.goods.domain.product.model.entity;

import com.github.chenzm77.goods.domain.product.model.vo.Money;
import com.github.chenzm77.goods.domain.product.model.valueobject.SkuSpec;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Sku implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long spuId;
    private List<SkuSpec> specs;
    private String specSignature;
    private Long price;
    private String image;
    private Integer status;
    private Long createTime;
    private Long updateTime;

    public void create() {
        long now = Instant.now().getEpochSecond();
        this.createTime = now;
        this.updateTime = now;
        this.status = status == null ? 1 : status;
    }

    public void touch() {
        this.updateTime = Instant.now().getEpochSecond();
    }

    public void changePrice(Money money) {
        this.price = money.getValue();
    }

    public void enable() {
        this.status = 1;
    }

    public void disable() {
        this.status = 0;
    }

    public boolean isEnabled() {
        return status != null && status == 1;
    }
}
