package com.github.chenzm77.payment.api;

import com.github.chenzm77.payment.api.dto.CreatePaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.CreatePaymentResponseDTO;
import com.github.chenzm77.payment.api.dto.PaymentDTO;
import com.github.chenzm77.payment.api.dto.QueryPaymentRequestDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentResponseDTO;
import com.github.chenzm77.payment.api.response.Response;

public interface IPaymentService {

    Response<CreatePaymentResponseDTO> createPayment(CreatePaymentCommandDTO request);

    Response<RefundPaymentResponseDTO> refundPayment(RefundPaymentCommandDTO request);

    Response<PaymentDTO> queryPayment(QueryPaymentRequestDTO request);
}
