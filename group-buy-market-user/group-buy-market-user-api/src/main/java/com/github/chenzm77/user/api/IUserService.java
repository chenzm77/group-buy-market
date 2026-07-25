package com.github.chenzm77.user.api;

import com.github.chenzm77.user.api.dto.*;

import java.util.List;

/**
 * User RPC 契约。所有方法直接返回 DTO/void，业务异常通过 AppException 抛出。
 * 调用方通过 Dubbo 链路捕获 AppException 处理业务失败。
 */
public interface IUserService {

    UserResponseDTO getProfile(Long userId);

    UserResponseDTO queryUserById(Long userId);

    UserResponseDTO queryUserByPhone(String phone);

    UserResponseDTO createUserByPhone(String phone);

    void updateProfile(Long userId, UpdateProfileRequestDTO request);

    List<AddressResponseDTO> listAddresses(Long userId);

    AddressResponseDTO addAddress(Long userId, AddAddressRequestDTO request);

    void updateAddress(Long userId, Long addressId, UpdateAddressRequestDTO request);

    void deleteAddress(Long userId, Long addressId);

    void setDefaultAddress(Long userId, Long addressId);

    List<UserResponseDTO> batchQueryUsers(List<Long> userIds);
}
