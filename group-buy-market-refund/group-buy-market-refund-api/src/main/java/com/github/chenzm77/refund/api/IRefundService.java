package com.github.chenzm77.refund.api;

import com.github.chenzm77.refund.api.dto.*;
import com.github.chenzm77.refund.api.response.Response;

public interface IRefundService {
    Response<ApplyRefundResponseDTO> applyForRefundOrder(ApplyRefundCommandDTO request);
    Response<Void> approveRefund(ApproveRefundCommandDTO request);
    Response<Void> rejectRefund(RejectRefundCommandDTO request);
    Response<Void> executeRefund(ExecuteRefundCommandDTO request);
    Response<RefundDTO> queryRefund(QueryRefundRequestDTO request);
}
