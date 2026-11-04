package com.github.chenzm77.marketing.trigger.rpc;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.api.dto.DrawRequestDTO;
import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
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
        when(app.draw(anyString(), anyLong(), anyLong())).thenReturn(DrawRecord.builder().drawId(1L).build());
        rpc.draw(DrawRequestDTO.builder().requestId("draw-1").userId(999L).lotteryActivityId(20L).build());
        ArgumentCaptor<Long> userId = ArgumentCaptor.forClass(Long.class);
        verify(app).draw(eq("draw-1"), userId.capture(), eq(20L));
        assertEquals(10L, userId.getValue());
    }

    @Test
    void anonymousDrawDoesNotReachApplicationService() {
        AppException error = assertThrows(AppException.class,
                () -> rpc.draw(DrawRequestDTO.builder().userId(999L).build()));
        assertEquals(ErrorCategory.INVALID_ARGUMENT, error.getCategory());
        verifyNoInteractions(app);
    }
}
