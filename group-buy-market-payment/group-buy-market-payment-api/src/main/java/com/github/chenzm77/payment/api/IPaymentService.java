package com.github.chenzm77.payment.api;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayPlugin;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.payment.api.dto.RefundReviewDTO;
import com.github.chenzm77.payment.api.dto.ListRefundReviewsRequestDTO;
import com.github.chenzm77.payment.api.dto.RetryReviewedRefundDTO;
import com.github.chenzm77.payment.api.dto.AlipayNotifyCommandDTO;
import com.github.chenzm77.payment.api.dto.CreatePaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.CreatePaymentResponseDTO;
import com.github.chenzm77.payment.api.dto.PaymentDTO;
import com.github.chenzm77.payment.api.dto.PaymentDecisionDTO;
import com.github.chenzm77.payment.api.dto.QueryPaymentRequestDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentResponseDTO;

/** Payment RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IPaymentService {

    @GatewayApi(path = "/api/payments/create", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request) throws AppException;

    /** 内部接口。在支付截止后向渠道核对最终支付结果。 */
    PaymentDecisionDTO queryPaymentDecision(Long orderId, long deadlineAt) throws AppException;

    RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/payments/detail", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN)
    PaymentDTO queryPayment(QueryPaymentRequestDTO request) throws AppException;

    /** 支付宝异步回调 RPC 入口。网关将 HTTP 参数转为 AlipayNotifyCommandDTO 后通过 Dubbo 调用 */
    @GatewayApi(path = "/api/payments/alipay/notify", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC,
            requestAdapter = "alipay-form.v1",
            responseAdapter = "alipay-text.v1",
            errorAdapter = "alipay-error.v1")
    String handleAlipayNotify(AlipayNotifyCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/payments/refund-reviews", method = GatewayHttpMethod.GET, access = GatewayAccess.ADMIN)
    java.util.List<RefundReviewDTO> listRefundReviews(ListRefundReviewsRequestDTO request) throws AppException;

    /** 人工核对后仅授权一次原流水重试。仍先查渠道，不允许人工直接指定资金终态。 */
    @GatewayApi(path = "/api/admin/payments/refund-reviews/retry", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void retryReviewedRefund(RetryReviewedRefundDTO request) throws AppException;
}
