package com.github.chenzm77.user.domain.user.service;

import com.github.chenzm77.user.domain.user.model.entity.AddressEntity;

import java.util.List;

public interface IAddressService {

    AddressEntity getOwnedAddress(Long userId, Long addressId);

    List<AddressEntity> listAddresses(Long userId);

    AddressEntity addAddress(Long userId, AddressEntity address);

    void updateAddress(Long userId, Long addressId, AddressEntity address);

    void deleteAddress(Long userId, Long addressId);

    void setDefaultAddress(Long userId, Long addressId);
}