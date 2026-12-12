package com.github.chenzm77.order.app.integration.outbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** inventory.command.topic:ReverseOrderInventory（只信 orderId，明细从库存总表读取） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReverseOrderInventoryCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private String refundNo;
    private Boolean restock;
    private Long orderId;
}
