package com.github.chenzm77.user.app.user;

import com.github.chenzm77.user.api.dto.*;
import com.github.chenzm77.user.app.acl.AccountBanSynchronizer;
import com.github.chenzm77.user.app.config.UserProfileProperties;
import com.github.chenzm77.user.domain.user.model.entity.AddressEntity;
import com.github.chenzm77.user.domain.user.model.entity.UserEntity;
import com.github.chenzm77.user.domain.user.service.IAddressService;
import com.github.chenzm77.user.domain.user.service.IUserService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 用户用例入口：接收 RPC DTO，调用领域服务，并组装公开或内部响应。 */
@Slf4j
@Service
public class UserApplicationService {

    @Resource
    private IUserService userService;

    @Resource
    private IAddressService addressService;

    @Resource
    private UserProfileProperties userProfileProperties;

    @Resource
    private AccountBanSynchronizer accountBanSynchronizer;

    @Resource
    private AccountBanTransaction accountBanTransaction;

    public UserProfileResponseDTO getProfile(Long userId) {
        return toUserProfileDTO(userService.getProfile(userId));
    }

    public UserResponseDTO queryUserById(Long userId) {
        return toUserDTO(userService.queryUserById(userId));
    }

    public UserResponseDTO queryUserByPublicId(String publicUserId) {
        return toUserDTO(userService.queryUserByPublicId(publicUserId));
    }

    public UserResponseDTO queryUserByPhone(String phone) {
        UserEntity user = userService.queryUserByPhone(phone);
        return user == null ? null : toUserDTO(user);
    }

    public UserResponseDTO createUserByPhone(String phone) {
        return toUserDTO(userService.createUserByPhone(phone, userProfileProperties.getDefaultAvatarUrl()));
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateProfile(Long userId, UpdateProfileRequestDTO request) {
        userService.updateProfile(userId, request.getNickname(), request.getAvatar());
    }

    public void banUser(Long adminId, BanUserRequestDTO request) {
        Long userId = accountBanTransaction.ban(request == null ? null : request.getPublicUserId());
        // 本地事务已提交。同步写 Auth 让已有会话尽快失效，RPC 失败时事件仍会投递。
        accountBanSynchronizer.synchronize(userId);
        log.info("event=user.account_banned adminId={} userId={}", adminId, userId);
    }

    public AddressResponseDTO queryUserAddress(Long userId, Long addressId) {
        return toAddressDTO(addressService.getOwnedAddress(userId, addressId));
    }

    public List<AddressResponseDTO> listAddresses(Long userId) {
        return addressService.listAddresses(userId).stream().map(this::toAddressDTO).collect(Collectors.toList());
    }

    @Transactional(rollbackFor = Exception.class)
    public AddressResponseDTO addAddress(Long userId, AddAddressRequestDTO request) {
        AddressEntity entity = new AddressEntity();
        entity.setReceiverName(request.getReceiverName());
        entity.setReceiverPhone(request.getReceiverPhone());
        entity.setProvince(request.getProvince());
        entity.setCity(request.getCity());
        entity.setDistrict(request.getDistrict());
        entity.setDetailAddress(request.getDetailAddress());
        return toAddressDTO(addressService.addAddress(userId, entity));
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateAddress(Long userId, UpdateAddressRequestDTO request) {
        AddressEntity entity = new AddressEntity();
        entity.setReceiverName(request.getReceiverName());
        entity.setReceiverPhone(request.getReceiverPhone());
        entity.setProvince(request.getProvince());
        entity.setCity(request.getCity());
        entity.setDistrict(request.getDistrict());
        entity.setDetailAddress(request.getDetailAddress());
        addressService.updateAddress(userId, request.getAddressId(), entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteAddress(Long userId, AddressIdRequestDTO request) {
        addressService.deleteAddress(userId, request.getAddressId());
    }

    @Transactional(rollbackFor = Exception.class)
    public void setDefaultAddress(Long userId, AddressIdRequestDTO request) {
        addressService.setDefaultAddress(userId, request.getAddressId());
    }

    public List<UserResponseDTO> batchQueryUsers(List<Long> userIds) {
        return userService.batchQueryUsers(userIds).stream().map(this::toUserDTO).collect(Collectors.toList());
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
