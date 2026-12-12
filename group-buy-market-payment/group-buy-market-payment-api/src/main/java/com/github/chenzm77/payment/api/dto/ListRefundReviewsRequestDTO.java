package com.github.chenzm77.payment.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ListRefundReviewsRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long afterOrderId;
    private Integer limit;
}
