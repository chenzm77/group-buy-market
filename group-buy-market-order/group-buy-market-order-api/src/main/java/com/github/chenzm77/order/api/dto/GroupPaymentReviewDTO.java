package com.github.chenzm77.order.api.dto;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class GroupPaymentReviewDTO implements Serializable {
    public enum Status { PAID, SETTLED, UNKNOWN }

    private Status status;
    private Long paidAt;
}
