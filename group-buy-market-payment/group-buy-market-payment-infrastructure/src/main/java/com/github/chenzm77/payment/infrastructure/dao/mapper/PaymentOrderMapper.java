package com.github.chenzm77.payment.infrastructure.dao.mapper;

import com.github.chenzm77.payment.infrastructure.dao.po.PaymentOrderPO;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface PaymentOrderMapper {

    PaymentOrderPO selectByOrderId(@Param("orderId") Long orderId);

    PaymentOrderPO selectByPaymentNo(@Param("paymentNo") String paymentNo);

    PaymentOrderPO lockByOrderId(@Param("orderId") Long orderId);

    void insert(PaymentOrderPO payment);

    int updateState(@Param("payment") PaymentOrderPO payment, @Param("previousStatus") String previousStatus);

    List<Long> findDuePayments(@Param("now") long now, @Param("limit") int limit);

    List<Long> findDueRefunds(@Param("now") long now, @Param("limit") int limit);

    int claimPaymentQuery(@Param("orderId") Long orderId, @Param("now") long now,
                          @Param("nextAttemptAt") long nextAttemptAt);

    int claimRefundAttempt(@Param("orderId") Long orderId, @Param("now") long now,
                            @Param("nextAttemptAt") long nextAttemptAt);

    List<PaymentOrderPO> findRefundReviews(@Param("afterOrderId") long afterOrderId, @Param("limit") int limit);
}
