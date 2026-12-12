package com.github.chenzm77.payment.app.integration.inbound.command;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ClosePaymentCommandMessage implements java.io.Serializable {
    private Long orderId;
}
