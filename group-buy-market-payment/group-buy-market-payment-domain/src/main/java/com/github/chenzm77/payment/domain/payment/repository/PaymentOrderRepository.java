package com.github.chenzm77.payment.domain.payment.repository;

import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import java.util.List;

public interface PaymentOrderRepository {

    PaymentOrder findByOrderId(Long orderId);

    PaymentOrder findByPaymentNo(String paymentNo);

    PaymentOrder lockByOrderId(Long orderId);

    /** 并发发起支付时返回同一业务订单的已提交支付单。 */
    PaymentOrder saveOrGet(PaymentOrder payment);

    boolean updateState(PaymentOrder payment, String previousStatus);

    List<Long> findDuePayments(long now, int limit);

    List<Long> findDueRefunds(long now, int limit);

    boolean claimPaymentQuery(Long id, long now, long nextQueryAt);

    boolean claimRefundAttempt(Long id, long now, long nextRetryAt);

    List<PaymentOrder> findRefundReviews(long afterOrderId, int limit);
}
