package com.github.chenzm77.payment.api;

import com.github.chenzm77.common.exception.AppException;

import com.github.chenzm77.payment.api.dto.AlipayNotifyCommandDTO;
import com.github.chenzm77.payment.api.dto.CreatePaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.CreatePaymentResponseDTO;
import com.github.chenzm77.payment.api.dto.PaymentDTO;
import com.github.chenzm77.payment.api.dto.QueryPaymentRequestDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentResponseDTO;

/** Payment RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IPaymentService {

    CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request) throws AppException;

    RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request) throws AppException;

    PaymentDTO queryPayment(QueryPaymentRequestDTO request) throws AppException;

    /** 支付宝异步回调 RPC 入口。网关将 HTTP 参数转为 AlipayNotifyCommandDTO 后通过 Dubbo 调用 */
    String handleAlipayNotify(AlipayNotifyCommandDTO request) throws AppException;
}
