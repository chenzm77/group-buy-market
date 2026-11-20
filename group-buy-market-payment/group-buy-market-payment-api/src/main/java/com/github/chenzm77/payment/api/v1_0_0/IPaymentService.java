package com.github.chenzm77.payment.api.v1_0_0;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayPlugin;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.payment.api.v1_0_0.dto.AlipayNotifyCommandDTO;
import com.github.chenzm77.payment.api.v1_0_0.dto.CreatePaymentCommandDTO;
import com.github.chenzm77.payment.api.v1_0_0.dto.CreatePaymentResponseDTO;
import com.github.chenzm77.payment.api.v1_0_0.dto.PaymentDTO;
import com.github.chenzm77.payment.api.v1_0_0.dto.QueryPaymentRequestDTO;
import com.github.chenzm77.payment.api.v1_0_0.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.payment.api.v1_0_0.dto.RefundPaymentResponseDTO;

/** Payment RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IPaymentService {

    String VERSION = "1.0.0";

    @GatewayApi(path = "/api/payments/create", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request) throws AppException;

    RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/payments/detail", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN)
    PaymentDTO queryPayment(QueryPaymentRequestDTO request) throws AppException;

    /** 支付宝异步回调 RPC 入口。网关将 HTTP 参数转为 AlipayNotifyCommandDTO 后通过 Dubbo 调用 */
    @GatewayApi(path = "/api/payments/alipay/notify", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC,
            requestAdapter = "alipay-form.v1",
            responseAdapter = "alipay-text.v1",
            errorAdapter = "alipay-error.v1")
    String handleAlipayNotify(AlipayNotifyCommandDTO request) throws AppException;
}
