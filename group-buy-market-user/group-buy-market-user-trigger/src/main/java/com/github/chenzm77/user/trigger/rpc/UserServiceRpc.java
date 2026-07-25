package com.github.chenzm77.user.trigger.rpc;

import com.github.chenzm77.user.api.IUserService;
import com.github.chenzm77.user.api.dto.*;
import com.github.chenzm77.user.app.user.UserApplicationService;
import com.github.chenzm77.user.domain.user.model.entity.AddressEntity;
import com.github.chenzm77.user.domain.user.model.entity.UserEntity;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

/**
 * User RPC 实现。不返回 Response<T>，业务异常通过 AppException 向外抛出。
 * 后续网关层统一 catch AppException 并构建 HTTP Response。
 */
@DubboService(version = "1.0.0")
public class UserServiceRpc implements IUserService {

    @Resource
    private UserApplicationService userApplicationService;

    @Override
    public UserResponseDTO getProfile(Long userId) {
        return toUserDTO(userApplicationService.getProfile(userId));
    }

    @Override
    public UserResponseDTO queryUserById(Long userId) {
        return toUserDTO(userApplicationService.queryUserById(userId));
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
    public void updateProfile(Long userId, UpdateProfileRequestDTO request) {
        userApplicationService.updateProfile(userId, request.getNickname(), request.getAvatar());
    }

    @Override
    public List<AddressResponseDTO> listAddresses(Long userId) {
        return userApplicationService.listAddresses(userId).stream()
                .map(this::toAddressDTO).collect(Collectors.toList());
    }

    @Override
    public AddressResponseDTO addAddress(Long userId, AddAddressRequestDTO request) {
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
    public void updateAddress(Long userId, Long addressId, UpdateAddressRequestDTO request) {
        AddressEntity entity = new AddressEntity();
        entity.setReceiverName(request.getReceiverName());
        entity.setReceiverPhone(request.getReceiverPhone());
        entity.setProvince(request.getProvince());
        entity.setCity(request.getCity());
        entity.setDistrict(request.getDistrict());
        entity.setDetailAddress(request.getDetailAddress());
        userApplicationService.updateAddress(userId, addressId, entity);
    }

    @Override
    public void deleteAddress(Long userId, Long addressId) {
        userApplicationService.deleteAddress(userId, addressId);
    }

    @Override
    public void setDefaultAddress(Long userId, Long addressId) {
        userApplicationService.setDefaultAddress(userId, addressId);
    }

    @Override
    public List<UserResponseDTO> batchQueryUsers(List<Long> userIds) {
        return userApplicationService.batchQueryUsers(userIds).stream()
                .map(this::toUserDTO).collect(Collectors.toList());
    }

    private UserResponseDTO toUserDTO(UserEntity user) {
        return UserResponseDTO.builder()
                .id(user.getId())
                .phone(user.getPhone())
                .nickname(user.getNickname())
                .avatar(user.getAvatar())
                .role(user.getRole())
                .status(user.getStatus())
                .build();
    }

    private AddressResponseDTO toAddressDTO(AddressEntity a) {
        return AddressResponseDTO.builder()
                .id(a.getId()).userId(a.getUserId())
                .receiverName(a.getReceiverName()).receiverPhone(a.getReceiverPhone())
                .province(a.getProvince()).city(a.getCity())
                .district(a.getDistrict()).detailAddress(a.getDetailAddress())
                .isDefault(a.getIsDefault()).build();
    }
}
