package com.github.chenzm77.order.api.dto;

import java.io.Serializable;
import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ListFailedSystemRefundsRequestDTO implements Serializable {
    private Long afterOrderId;
    private Integer limit;
}
