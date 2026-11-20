package com.github.chenzm77.marketing.trigger.rpc;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.api.v1_0_0.dto.DrawRequestDTO;
import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import com.github.chenzm77.marketing.trigger.context.RpcUserContext;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MarketingGatewayIdentityTest {
    private final MarketingApplicationService app = mock(MarketingApplicationService.class);
    private final MarketingServiceRpc rpc = new MarketingServiceRpc();

    MarketingGatewayIdentityTest() {
        ReflectionTestUtils.setField(rpc, "marketingApplicationService", app);
        ReflectionTestUtils.setField(rpc, "rpcUserContext", new RpcUserContext());
    }

    @AfterEach
    void clearIdentity() { RpcContext.getServerAttachment().clearAttachments(); }

    @Test
    void clientCannotChooseAnotherUsersLotteryIdentity() {
        RpcContext.getServerAttachment().setAttachment("x-gbm-user-id", "10");
        rpc.draw(DrawRequestDTO.builder().requestId("draw-1").userId(999L).lotteryActivityId(20L).build());
        ArgumentCaptor<DrawRequestDTO> request = ArgumentCaptor.forClass(DrawRequestDTO.class);
        verify(app).draw(request.capture());
        assertEquals(10L, request.getValue().getUserId());
    }

    @Test
    void anonymousDrawDoesNotReachApplicationService() {
        AppException error = assertThrows(AppException.class,
                () -> rpc.draw(DrawRequestDTO.builder().userId(999L).build()));
        assertEquals(ErrorCategory.INVALID_ARGUMENT, error.getCategory());
        verifyNoInteractions(app);
    }
}
