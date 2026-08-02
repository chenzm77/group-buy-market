package com.github.chenzm77.refund.api;

import com.github.chenzm77.refund.api.dto.*;

/** Refund RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IRefundService {
    ApplyRefundResponseDTO applyForRefundOrder(ApplyRefundCommandDTO request);
    void approveRefund(ApproveRefundCommandDTO request);
    void rejectRefund(RejectRefundCommandDTO request);
    void executeRefund(ExecuteRefundCommandDTO request);
    RefundDTO queryRefund(QueryRefundRequestDTO request);
}
