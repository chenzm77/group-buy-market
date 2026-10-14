package com.github.chenzm77.refund.domain.acl;

/** 用户申请退单前的只读订单归属检查，不参与系统退款。 */
public interface OrderProvider {
    void assertOrderOwner(Long orderId, Long userId);
}
