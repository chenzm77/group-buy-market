package com.github.chenzm77.user.api;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.user.api.dto.*;

import java.util.List;

/**
 * User RPC 契约。
 * 当前用户接口不传 userId（从 RpcContext attachment 获取），
 * 内部查询接口保留 userId 参数。
 */
public interface IUserService {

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

    @GatewayApi(path = "/api/admin/users/ban", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void banUser(BanUserRequestDTO request) throws AppException;

    // ===== 内部查询接口（显式传 userId）=====

    AddressResponseDTO queryUserAddress(Long userId, Long addressId) throws AppException;

    UserResponseDTO queryUserById(Long userId) throws AppException;

    UserResponseDTO queryUserByPublicId(String publicUserId) throws AppException;

    UserResponseDTO queryUserByPhone(String phone) throws AppException;

    /** 按手机号返回已有用户；不存在时创建并返回。同一手机号的并发请求返回同一用户。 */
    UserResponseDTO createUserByPhone(String phone) throws AppException;

    List<UserResponseDTO> batchQueryUsers(List<Long> userIds) throws AppException;
}
