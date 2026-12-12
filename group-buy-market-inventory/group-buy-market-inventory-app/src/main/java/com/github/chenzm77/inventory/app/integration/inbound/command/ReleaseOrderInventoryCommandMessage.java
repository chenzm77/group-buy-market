package com.github.chenzm77.inventory.app.integration.inbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** inventory.command.topic:ReleaseOrderInventory（只信 orderId，明细从本地总表读取） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReleaseOrderInventoryCommandMessage implements Serializable {
    private static final long serialVersionUID = 1L;
    private Long orderId;
    private String reason;
}