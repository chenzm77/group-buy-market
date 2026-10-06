package com.github.chenzm77.user.api;

import com.github.chenzm77.user.api.dto.*;

import java.util.List;

/**
 * User RPC 契约。
 * 当前用户接口不传 userId（从 RpcContext attachment 获取），
 * 内部查询接口保留 userId 参数。
 */
public interface IUserService {

    // ===== 当前用户接口（userId 来自 RpcContext）=====

    UserResponseDTO getProfile();

    void updateProfile(UpdateProfileRequestDTO request);

    List<AddressResponseDTO> listAddresses();

    AddressResponseDTO addAddress(AddAddressRequestDTO request);

    void updateAddress(Long addressId, UpdateAddressRequestDTO request);

    void deleteAddress(Long addressId);

    void setDefaultAddress(Long addressId);

    // ===== 内部查询接口（显式传 userId）=====

    UserResponseDTO queryUserById(Long userId);

    UserResponseDTO queryUserByPublicId(String publicUserId);

    UserResponseDTO queryUserByPhone(String phone);

    UserResponseDTO createUserByPhone(String phone);

    List<UserResponseDTO> batchQueryUsers(List<Long> userIds);
}
