package com.github.chenzm77.user.trigger.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.user.api.dto.BanUserRequestDTO;
import com.github.chenzm77.user.api.dto.UserProfileResponseDTO;
import com.github.chenzm77.user.api.dto.UserResponseDTO;
import com.github.chenzm77.user.app.user.UserApplicationService;
import com.github.chenzm77.user.domain.user.model.entity.UserEntity;
import com.github.chenzm77.user.domain.user.service.IUserService;
import com.github.chenzm77.user.trigger.context.RpcUserContext;
import com.github.chenzm77.user.types.enums.ResponseCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 只检查 RPC 出口的数据边界，不启动 Spring、Dubbo 或外部组件。 */
class UserServiceRpcProfileTest {
    private static final Long USER_ID = 101L;
    private static final String PHONE = "13800138000";
    private static final String PUBLIC_USER_ID = "5c8b15f1dc0d47ef95cd8fe02fd38c50";

    private final UserApplicationService application = new UserApplicationService();
    private final IUserService users = mock(IUserService.class);
    private final RpcUserContext userContext = mock(RpcUserContext.class);
    private final UserServiceRpc rpc = new UserServiceRpc();
    private final UserEntity user = UserEntity.builder()
            .id(USER_ID).publicUserId(PUBLIC_USER_ID).phone(PHONE)
            .nickname("测试用户").avatar("https://example.invalid/avatar.png")
            .role("USER").status(1).build();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(application, "userService", users);
        ReflectionTestUtils.setField(rpc, "userApplicationService", application);
        ReflectionTestUtils.setField(rpc, "rpcUserContext", userContext);
    }

    @Test
    void profileReturnsPublicFieldsWithoutInternalUserId() {
        when(userContext.getUserIdRequired()).thenReturn(USER_ID);
        when(users.getProfile(USER_ID)).thenReturn(user);

        UserProfileResponseDTO result = rpc.getProfile();

        assertThat(result.getPublicUserId()).isEqualTo(PUBLIC_USER_ID);
        assertThat(result.getPhone()).isEqualTo(PHONE);
        assertThat(result.getNickname()).isEqualTo(user.getNickname());
        assertThat(result.getAvatar()).isEqualTo(user.getAvatar());
        assertThat(result.getRole()).isEqualTo(user.getRole());
        assertThat(result.getStatus()).isEqualTo(user.getStatus());
        JsonNode json = new ObjectMapper().valueToTree(result);
        assertThat(json.size()).isEqualTo(6);
        assertThat(json.has("id")).isFalse();
        assertThat(json.has("userId")).isFalse();
        verify(users).getProfile(USER_ID);
    }

    @Test
    void onlyAnAdminCanBanAUser() {
        var request = BanUserRequestDTO.builder().publicUserId(PUBLIC_USER_ID).build();
        when(userContext.getUserIdRequired()).thenReturn(42L);
        var denied = assertThrows(AppException.class, () -> rpc.banUser(request));
        assertThat(denied.getCode()).isEqualTo(ResponseCode.ADMIN_REQUIRED.getCode());
        verifyNoInteractions(users);

        var userApplicationService = mock(UserApplicationService.class);
        ReflectionTestUtils.setField(rpc, "userApplicationService", userApplicationService);
        when(userContext.isAdmin()).thenReturn(true);
        rpc.banUser(request);
        verify(userApplicationService).banUser(42L, request);
    }

    @Test
    void internalPhoneQueryStillReturnsInternalUserIdForAuth() {
        when(users.queryUserByPhone(PHONE)).thenReturn(user);

        UserResponseDTO result = rpc.queryUserByPhone(PHONE);

        assertThat(result.getId()).isEqualTo(USER_ID);
        assertThat(result.getPublicUserId()).isEqualTo(PUBLIC_USER_ID);
    }
}
