package com.github.chenzm77.fulfillment.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ListFulfillmentsRequestDTO implements Serializable {
    private String status;
    private Integer page;
    private Integer pageSize;
}
