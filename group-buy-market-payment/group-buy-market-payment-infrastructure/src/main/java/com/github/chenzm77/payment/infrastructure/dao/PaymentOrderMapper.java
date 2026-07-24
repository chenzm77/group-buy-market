package com.github.chenzm77.payment.infrastructure.dao;

import com.github.chenzm77.payment.infrastructure.dao.po.PaymentOrderPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PaymentOrderMapper {

    PaymentOrderPO selectByOrderId(@Param("orderId") Long orderId);

    PaymentOrderPO selectByPaymentNo(@Param("paymentNo") String paymentNo);

    void insert(PaymentOrderPO po);

    void update(PaymentOrderPO po);

    int casUpdateStatus(@Param("id") Long id, @Param("fromStatus") String fromStatus, @Param("toStatus") String toStatus);
}
