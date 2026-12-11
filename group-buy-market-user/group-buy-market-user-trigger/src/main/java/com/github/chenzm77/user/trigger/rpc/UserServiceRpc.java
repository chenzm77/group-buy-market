package com.github.chenzm77.user.trigger.rpc;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.user.api.IUserService;
import com.github.chenzm77.user.api.dto.*;
import com.github.chenzm77.user.app.user.UserApplicationService;
import com.github.chenzm77.user.trigger.context.RpcUserContext;
import com.github.chenzm77.user.types.enums.ResponseCode;
import jakarta.annotation.Resource;
import java.util.List;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.user.trigger.Application;

@DubboService(version = Application.SERVICE_VERSION)
public class UserServiceRpc implements IUserService {

    @Resource
    private UserApplicationService userApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    // ===== 当前用户接口：从 RpcContext 取 userId =====

    @Override
    public UserProfileResponseDTO getProfile() {
        Long userId = rpcUserContext.getUserIdRequired();
        return userApplicationService.getProfile(userId);
    }

    @Override
    public void updateProfile(UpdateProfileRequestDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        userApplicationService.updateProfile(userId, request);
    }

    @Override
    public List<AddressResponseDTO> listAddresses() {
        Long userId = rpcUserContext.getUserIdRequired();
        return userApplicationService.listAddresses(userId);
    }

    @Override
    public AddressResponseDTO queryUserAddress(Long userId, Long addressId) {
        return userApplicationService.queryUserAddress(userId, addressId);
    }

    @Override
    public AddressResponseDTO addAddress(AddAddressRequestDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        return userApplicationService.addAddress(userId, request);
    }

    @Override
    public void updateAddress(UpdateAddressRequestDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        userApplicationService.updateAddress(userId, request);
    }

    @Override
    public void deleteAddress(AddressIdRequestDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        userApplicationService.deleteAddress(userId, request);
    }

    @Override
    public void setDefaultAddress(AddressIdRequestDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        userApplicationService.setDefaultAddress(userId, request);
    }

    @Override
    public void banUser(BanUserRequestDTO request) {
        Long adminId = rpcUserContext.getUserIdRequired();
        userApplicationService.banUser(adminId, request);
    }

    // ===== 内部查询接口：显式传 userId =====

    @Override
    public UserResponseDTO queryUserById(Long userId) {
        return userApplicationService.queryUserById(userId);
    }

    @Override
    public UserResponseDTO queryUserByPublicId(String publicUserId) {
        return userApplicationService.queryUserByPublicId(publicUserId);
    }

    @Override
    public UserResponseDTO queryUserByPhone(String phone) {
        return userApplicationService.queryUserByPhone(phone);
    }

    @Override
    public UserResponseDTO createUserByPhone(String phone) {
        return userApplicationService.createUserByPhone(phone);
    }

    @Override
    public List<UserResponseDTO> batchQueryUsers(List<Long> userIds) {
        return userApplicationService.batchQueryUsers(userIds);
    }

}
