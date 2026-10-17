package com.github.chenzm77.user.domain.user.service.impl;

import com.github.chenzm77.user.domain.user.repository.IAddressRepository;
import com.github.chenzm77.user.domain.user.repository.IUserRepository;
import com.github.chenzm77.user.domain.user.model.entity.AddressEntity;
import com.github.chenzm77.user.domain.user.model.entity.UserEntity;
import com.github.chenzm77.user.domain.user.service.IAddressService;
import com.github.chenzm77.user.types.common.Constants;
import com.github.chenzm77.user.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.List;

@Slf4j
@Service
public class AddressServiceImpl implements IAddressService {

    @Resource
    private IAddressRepository addressRepository;

    @Resource
    private IUserRepository userRepository;

    @Override
    public List<AddressEntity> listAddresses(Long userId) {
        UserEntity user = userRepository.queryUserById(userId);
        if (user == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        List<AddressEntity> addresses = addressRepository.queryByUserId(userId);
        log.debug("event=user.addresses.queried userId={} returnedCount={}",
                userId, addresses == null ? 0 : addresses.size());
        return addresses;
    }

    @Override
    public AddressEntity addAddress(Long userId, AddressEntity address) {
        UserEntity user = userRepository.queryUserById(userId);
        if (user == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        address.setUserId(userId);
        List<AddressEntity> existing = addressRepository.queryByUserId(userId);
        if (existing == null || existing.isEmpty()) {
            address.setIsDefault(Constants.AddressConst.IS_DEFAULT);
        } else {
            address.setIsDefault(Constants.AddressConst.NOT_DEFAULT);
        }
        boolean saved = addressRepository.save(address);
        if (saved) {
            log.info("event=user.address.created userId={} addressId={} isDefault={}",
                    userId, address.getId(), address.getIsDefault());
        } else {
            log.warn("event=user.address.create_no_rows userId={} addressId={}", userId, address.getId());
        }
        return address;
    }

    @Override
    public void updateAddress(Long userId, Long addressId, AddressEntity address) {
        AddressEntity exist = addressRepository.queryById(addressId);
        if (exist == null || !exist.getUserId().equals(userId)) {
            throw new AppException(
                    ResponseCode.ADDRESS_NOT_FOUND.getCode(),
                    ResponseCode.ADDRESS_NOT_FOUND.getInfo(),
                    ResponseCode.ADDRESS_NOT_FOUND.getCategory());
        }
        address.setId(addressId);
        address.setUserId(userId);
        address.setIsDefault(exist.getIsDefault());
        boolean updated = addressRepository.update(address);
        if (updated) {
            log.info("event=user.address.updated userId={} addressId={}", userId, addressId);
        } else {
            log.warn("event=user.address.update_no_rows userId={} addressId={}", userId, addressId);
        }
    }

    @Override
    public void deleteAddress(Long userId, Long addressId) {
        AddressEntity exist = addressRepository.queryById(addressId);
        if (exist == null || !exist.getUserId().equals(userId)) {
            throw new AppException(
                    ResponseCode.ADDRESS_NOT_FOUND.getCode(),
                    ResponseCode.ADDRESS_NOT_FOUND.getInfo(),
                    ResponseCode.ADDRESS_NOT_FOUND.getCategory());
        }
        boolean deleted = addressRepository.delete(addressId, userId);
        if (deleted) {
            log.info("event=user.address.deleted userId={} addressId={}", userId, addressId);
        } else {
            log.warn("event=user.address.delete_no_rows userId={} addressId={}", userId, addressId);
        }
    }

    @Override
    public void setDefaultAddress(Long userId, Long addressId) {
        AddressEntity exist = addressRepository.queryById(addressId);
        if (exist == null || !exist.getUserId().equals(userId)) {
            throw new AppException(
                    ResponseCode.ADDRESS_NOT_FOUND.getCode(),
                    ResponseCode.ADDRESS_NOT_FOUND.getInfo(),
                    ResponseCode.ADDRESS_NOT_FOUND.getCategory());
        }
        addressRepository.clearDefault(userId);
        boolean updated = addressRepository.setDefault(addressId, userId);
        if (updated) {
            log.info("event=user.address.default_set userId={} addressId={}", userId, addressId);
        } else {
            log.warn("event=user.address.default_no_rows userId={} addressId={}", userId, addressId);
        }
    }
}
