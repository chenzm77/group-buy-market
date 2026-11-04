package com.github.chenzm77.refund.trigger.rpc;

import com.github.chenzm77.refund.api.dto.ApplyRefundResponseDTO;
import com.github.chenzm77.refund.api.dto.RefundDTO;
import com.github.chenzm77.refund.app.integration.outbound.event.*;
import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class RefundRpcAssembler {

    private RefundRpcAssembler() {
    }

    static ApplyRefundResponseDTO toApplyResponse(RefundOrder o) {
        return ApplyRefundResponseDTO.builder().refundId(o.getId()).refundNo(o.getRefundNo()).status(o.getStatus()).build();
    }

    static RefundDTO toResponse(RefundOrder o) {
        return RefundDTO.builder().id(o.getId()).refundNo(o.getRefundNo()).orderId(o.getOrderId()).userId(o.getUserId())
                .reason(o.getReason()).status(o.getStatus()).approveUserId(o.getApproveUserId())
                .approveTime(o.getApproveTime()).rejectReason(o.getRejectReason()).failReason(o.getFailReason())
                .createTime(o.getCreateTime()).updateTime(o.getUpdateTime()).build();
    }
}

