package com.github.chenzm77.refund.app.acl;

public interface OrderProvider {
    OrderSnapshot getOwnedOrder(Long orderId, Long userId);

    record OrderSnapshot(Long orderId, Long userId, Long payableAmount, String status) {}
}
