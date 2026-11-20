package com.github.chenzm77.user.trigger.rpc;

import com.github.chenzm77.user.api.v1_0_0.IUserService;
import com.github.chenzm77.user.api.v1_0_0.dto.AddressIdRequestDTO;
import com.github.chenzm77.user.api.v1_0_0.dto.UpdateAddressRequestDTO;
import com.github.chenzm77.user.app.user.UserApplicationService;
import com.github.chenzm77.user.trigger.context.RpcUserContext;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserGatewayAddressTest {
    private final UserApplicationService app = mock(UserApplicationService.class);
    private final UserServiceRpc rpc = new UserServiceRpc();

    UserGatewayAddressTest() {
        ReflectionTestUtils.setField(rpc, "userApplicationService", app);
        ReflectionTestUtils.setField(rpc, "rpcUserContext", new RpcUserContext());
        RpcContext.getServerAttachment().setAttachment("x-gbm-user-id", "10");
    }

    @AfterEach
    void clearIdentity() { RpcContext.getServerAttachment().clearAttachments(); }

    @Test
    void singleDtoAddressUpdateDelegatesWithTrustedIdentityAndAddressId() {
        UpdateAddressRequestDTO request = UpdateAddressRequestDTO.builder()
                .addressId(7L).receiverName("张三").build();
        rpc.updateAddress(request);
        verify(app).updateAddress(eq(10L), same(request));
    }

    @Test
    void deleteAndDefaultAddressPassTrustedIdentityToApplicationService() {
        AddressIdRequestDTO request = AddressIdRequestDTO.builder().addressId(7L).build();
        rpc.deleteAddress(request);
        rpc.setDefaultAddress(request);
        verify(app).deleteAddress(10L, request);
        verify(app).setDefaultAddress(10L, request);
    }

    @Test
    void legacyRpcSignaturesAreRemoved() {
        assertThrows(NoSuchMethodException.class,
                () -> IUserService.class.getMethod("updateAddress", Long.class, UpdateAddressRequestDTO.class));
        assertThrows(NoSuchMethodException.class,
                () -> IUserService.class.getMethod("deleteAddress", Long.class));
        assertThrows(NoSuchMethodException.class,
                () -> IUserService.class.getMethod("setDefaultAddress", Long.class));
    }
}
