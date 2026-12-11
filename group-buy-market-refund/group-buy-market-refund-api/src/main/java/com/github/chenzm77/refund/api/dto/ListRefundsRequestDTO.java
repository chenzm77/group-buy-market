package com.github.chenzm77.refund.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ListRefundsRequestDTO implements Serializable {
    private String status;
    private Integer page;
    private Integer pageSize;
}
