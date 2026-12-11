package com.github.chenzm77.order.app.acl;

import com.github.chenzm77.order.domain.order.model.valueobject.ShippingAddress;

public interface UserAddressProvider {
    ShippingAddress getShippingAddress(Long userId, Long addressId);
}
