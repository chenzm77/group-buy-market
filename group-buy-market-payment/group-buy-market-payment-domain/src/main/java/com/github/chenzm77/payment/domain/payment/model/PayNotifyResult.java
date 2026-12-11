package com.github.chenzm77.payment.domain.payment.model;

import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 支付宝回调处理结果。
 * statusChanged=true 表示本次回调真实变更了支付状态（PAYING→SUCCESS），可发布 PaymentSuccessEvent。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PayNotifyResult {
    private PaymentOrder paymentOrder;
    private boolean statusChanged;
    private Long paidAt;
}
