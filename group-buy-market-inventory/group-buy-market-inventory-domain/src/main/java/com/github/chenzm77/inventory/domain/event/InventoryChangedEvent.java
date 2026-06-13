package com.github.chenzm77.inventory.domain.event;

import lombok.Getter;

@Getter
public class InventoryChangedEvent extends DomainEvent {
    private static final long serialVersionUID = 1L;

    private final Long orderId;
    private final Long skuId;
    private final String bizType;

    public InventoryChangedEvent(Long orderId, Long skuId, String bizType) {
        super();
        this.orderId = orderId;
        this.skuId = skuId;
        this.bizType = bizType;
    }
}
