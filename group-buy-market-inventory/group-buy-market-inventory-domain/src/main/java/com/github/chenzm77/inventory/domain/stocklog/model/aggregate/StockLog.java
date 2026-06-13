package com.github.chenzm77.inventory.domain.stocklog.model.aggregate;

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
public class StockLog implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String bizKey;
    private String bizType;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
    private Long createTime;

    public void create() {
        this.createTime = Instant.now().getEpochSecond();
    }
}
