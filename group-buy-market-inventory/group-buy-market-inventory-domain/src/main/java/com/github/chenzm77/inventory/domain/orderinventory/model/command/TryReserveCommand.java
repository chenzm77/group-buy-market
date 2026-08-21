package com.github.chenzm77.inventory.domain.orderinventory.model.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * 库存 TCC Try 领域命令（orderId 幂等，不传 requestId，无同步 Confirm/Cancel）。
 * 一单一 SPU、多 SKU；Inventory 原子预留全部明细。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TryReserveCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long spuId;
    private Long activityId;
    private List<TryReserveItem> items;
}
