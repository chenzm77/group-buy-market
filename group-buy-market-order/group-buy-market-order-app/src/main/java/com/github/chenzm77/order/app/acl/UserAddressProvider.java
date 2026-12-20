package com.github.chenzm77.order.app.acl;

import com.github.chenzm77.order.domain.order.model.valueobject.ShippingAddress;

import java.util.concurrent.CompletableFuture;

public interface UserAddressProvider {
    CompletableFuture<ShippingAddress> getShippingAddressAsync(Long userId, Long addressId);
}
