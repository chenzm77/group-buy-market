package com.github.chenzm77.user.api.v1_0_0;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.user.api.v1_0_0.dto.*;

import java.util.List;

/**
 * User RPC 契约。
 * 当前用户接口不传 userId（从 RpcContext attachment 获取），
 * 内部查询接口保留 userId 参数。
 */
public interface IUserService {

    String VERSION = "1.0.0";

    // ===== 当前用户接口（userId 来自 RpcContext）=====

    @GatewayApi(path = "/api/users/profile", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN)
    UserProfileResponseDTO getProfile() throws AppException;

    @GatewayApi(path = "/api/users/profile", method = GatewayHttpMethod.PATCH, access = GatewayAccess.LOGIN)
    void updateProfile(UpdateProfileRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/users/addresses", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN)
    List<AddressResponseDTO> listAddresses() throws AppException;

    @GatewayApi(path = "/api/users/addresses", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    AddressResponseDTO addAddress(AddAddressRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/users/addresses/update", method = GatewayHttpMethod.PUT, access = GatewayAccess.LOGIN)
    void updateAddress(UpdateAddressRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/users/addresses/delete", method = GatewayHttpMethod.DELETE, access = GatewayAccess.LOGIN)
    void deleteAddress(AddressIdRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/users/addresses/default", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    void setDefaultAddress(AddressIdRequestDTO request) throws AppException;

    // ===== 内部查询接口（显式传 userId）=====

    UserResponseDTO queryUserById(Long userId) throws AppException;

    UserResponseDTO queryUserByPublicId(String publicUserId) throws AppException;

    UserResponseDTO queryUserByPhone(String phone) throws AppException;

    UserResponseDTO createUserByPhone(String phone) throws AppException;

    List<UserResponseDTO> batchQueryUsers(List<Long> userIds) throws AppException;
}
