package com.github.chenzm77.refund.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConfirmReturnReceivedDTO implements Serializable {
    private Long refundId;
    private Long version;
    private Boolean restock;
}
