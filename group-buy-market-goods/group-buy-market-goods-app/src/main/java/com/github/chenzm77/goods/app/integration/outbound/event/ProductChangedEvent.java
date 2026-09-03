package com.github.chenzm77.goods.app.integration.outbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

/** 商品、SKU 或拼团活动配置已经变化，需要 Search 重建该 SPU 文档。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductChangedEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    @Builder.Default
    private String eventId = UUID.randomUUID().toString();
    private Long spuId;
    private String changeType;
    @Builder.Default
    private Long occurredAt = System.currentTimeMillis() / 1000;
}