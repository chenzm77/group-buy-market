package com.github.chenzm77.fulfillment.domain.fulfillment.model.valueobject;

import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class FulfillmentItem {
    private Long skuId;
    private Integer quantity;
}
