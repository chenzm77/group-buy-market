package com.github.chenzm77.user.trigger.rpc;

import com.github.chenzm77.user.api.IUserService;
import com.github.chenzm77.user.api.dto.*;
import com.github.chenzm77.user.app.user.UserApplicationService;
import com.github.chenzm77.user.domain.user.model.entity.AddressEntity;
import com.github.chenzm77.user.domain.user.model.entity.UserEntity;
import com.github.chenzm77.user.trigger.context.RpcUserContext;
import org.apache.dubbo.config.annotation.DubboService;

import jakarta.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

@DubboService(version = "1.0.0")
public class UserServiceRpc implements IUserService {

    @Resource
    private UserApplicationService userApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    // ===== 当前用户接口：从 RpcContext 取 userId =====

    @Override
    public UserProfileResponseDTO getProfile() {
        Long userId = rpcUserContext.getUserIdRequired();
        return toUserProfileDTO(userApplicationService.getProfile(userId));
    }

    @Override
    public void updateProfile(UpdateProfileRequestDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        userApplicationService.updateProfile(userId, request.getNickname(), request.getAvatar());
    }

    @Override
    public List<AddressResponseDTO> listAddresses() {
        Long userId = rpcUserContext.getUserIdRequired();
        return userApplicationService.listAddresses(userId).stream()
                .map(this::toAddressDTO).collect(Collectors.toList());
    }

    @Override
    public AddressResponseDTO addAddress(AddAddressRequestDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        AddressEntity entity = new AddressEntity();
        entity.setReceiverName(request.getReceiverName());
        entity.setReceiverPhone(request.getReceiverPhone());
        entity.setProvince(request.getProvince());
        entity.setCity(request.getCity());
        entity.setDistrict(request.getDistrict());
        entity.setDetailAddress(request.getDetailAddress());
        return toAddressDTO(userApplicationService.addAddress(userId, entity));
    }

    @Override
    public void updateAddress(UpdateAddressRequestDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        AddressEntity entity = new AddressEntity();
        entity.setReceiverName(request.getReceiverName());
        entity.setReceiverPhone(request.getReceiverPhone());
        entity.setProvince(request.getProvince());
        entity.setCity(request.getCity());
        entity.setDistrict(request.getDistrict());
        entity.setDetailAddress(request.getDetailAddress());
        userApplicationService.updateAddress(userId, request.getAddressId(), entity);
    }

    @Override
    public void deleteAddress(AddressIdRequestDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        userApplicationService.deleteAddress(userId, request.getAddressId());
    }

    @Override
    public void setDefaultAddress(AddressIdRequestDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        userApplicationService.setDefaultAddress(userId, request.getAddressId());
    }

    // ===== 内部查询接口：显式传 userId =====

    @Override
    public UserResponseDTO queryUserById(Long userId) {
        return toUserDTO(userApplicationService.queryUserById(userId));
    }

    @Override
    public UserResponseDTO queryUserByPublicId(String publicUserId) {
        return toUserDTO(userApplicationService.queryUserByPublicId(publicUserId));
    }

    @Override
    public UserResponseDTO queryUserByPhone(String phone) {
        UserEntity user = userApplicationService.queryUserByPhone(phone);
        return user == null ? null : toUserDTO(user);
    }

    @Override
    public UserResponseDTO createUserByPhone(String phone) {
        return toUserDTO(userApplicationService.createUserByPhone(phone));
    }

    @Override
    public List<UserResponseDTO> batchQueryUsers(List<Long> userIds) {
        return userApplicationService.batchQueryUsers(userIds).stream()
                .map(this::toUserDTO).collect(Collectors.toList());
    }

    private UserProfileResponseDTO toUserProfileDTO(UserEntity user) {
        return UserProfileResponseDTO.builder()
                .publicUserId(user.getPublicUserId()).phone(user.getPhone())
                .nickname(user.getNickname()).avatar(user.getAvatar())
                .role(user.getRole()).status(user.getStatus()).build();
    }

    private UserResponseDTO toUserDTO(UserEntity user) {
        return UserResponseDTO.builder()
                .id(user.getId()).publicUserId(user.getPublicUserId()).phone(user.getPhone())
                .nickname(user.getNickname()).avatar(user.getAvatar())
                .role(user.getRole()).status(user.getStatus()).build();
    }

    private AddressResponseDTO toAddressDTO(AddressEntity a) {
        return AddressResponseDTO.builder()
                .id(a.getId())
                .receiverName(a.getReceiverName()).receiverPhone(a.getReceiverPhone())
                .province(a.getProvince()).city(a.getCity())
                .district(a.getDistrict()).detailAddress(a.getDetailAddress())
                .isDefault(a.getIsDefault()).build();
    }
}
