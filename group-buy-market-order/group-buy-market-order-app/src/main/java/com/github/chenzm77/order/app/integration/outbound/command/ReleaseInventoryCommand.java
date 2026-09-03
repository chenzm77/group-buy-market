package com.github.chenzm77.order.app.integration.outbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** v2：inventory.command.topic:ReleaseInventory（只信 orderId，明细从库存总表读取） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReleaseInventoryCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private String reason;
}
