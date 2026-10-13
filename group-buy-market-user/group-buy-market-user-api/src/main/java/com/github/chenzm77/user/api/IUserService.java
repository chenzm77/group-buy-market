package com.github.chenzm77.user.api;

import com.github.chenzm77.common.exception.AppException;

import com.github.chenzm77.user.api.dto.*;

import java.util.List;

/**
 * User RPC 契约。
 * 当前用户接口不传 userId（从 RpcContext attachment 获取），
 * 内部查询接口保留 userId 参数。
 */
public interface IUserService {

    // ===== 当前用户接口（userId 来自 RpcContext）=====

    UserResponseDTO getProfile() throws AppException;

    void updateProfile(UpdateProfileRequestDTO request) throws AppException;

    List<AddressResponseDTO> listAddresses() throws AppException;

    AddressResponseDTO addAddress(AddAddressRequestDTO request) throws AppException;

    void updateAddress(Long addressId, UpdateAddressRequestDTO request) throws AppException;

    void deleteAddress(Long addressId) throws AppException;

    void setDefaultAddress(Long addressId) throws AppException;

    // ===== 内部查询接口（显式传 userId）=====

    UserResponseDTO queryUserById(Long userId) throws AppException;

    UserResponseDTO queryUserByPublicId(String publicUserId) throws AppException;

    UserResponseDTO queryUserByPhone(String phone) throws AppException;

    UserResponseDTO createUserByPhone(String phone) throws AppException;

    List<UserResponseDTO> batchQueryUsers(List<Long> userIds) throws AppException;
}
