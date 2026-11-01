package com.github.chenzm77.auth.infrastructure.adapter.acl;

import com.aliyun.dypnsapi20170525.Client;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeRequest;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeResponse;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeResponseBody;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeResponseBody.CheckSmsVerifyCodeResponseBodyModel;
import com.aliyun.teautil.models.RuntimeOptions;
import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 仅模拟 SDK 返回值，不启动 Spring、不连接阿里云，也不发送短信。 */
class AliyunPnvsSmsVerifyProviderTest {
    private Client client;
    private AliyunPnvsSmsVerifyProvider provider;

    @BeforeEach
    void setUp() {
        client = mock(Client.class);
        provider = new AliyunPnvsSmsVerifyProvider();
        ReflectionTestUtils.setField(provider, "aliyunPnvsClient", client);
    }

    @ParameterizedTest
    @MethodSource("verificationResults")
    void acceptsOnlySuccessfulCallWithExplicitPass(Boolean success, String verifyResult, boolean expected) throws Exception {
        var body = new CheckSmsVerifyCodeResponseBody().setSuccess(success)
                .setModel(new CheckSmsVerifyCodeResponseBodyModel().setVerifyResult(verifyResult));
        when(client.checkSmsVerifyCodeWithOptions(any(), any())).thenReturn(new CheckSmsVerifyCodeResponse().setBody(body));

        assertEquals(expected, provider.checkVerifyCode(new PhoneNumber("13800000000"), "123456"));
        var request = ArgumentCaptor.forClass(CheckSmsVerifyCodeRequest.class);
        verify(client).checkSmsVerifyCodeWithOptions(request.capture(), any(RuntimeOptions.class));
        assertEquals("13800000000", request.getValue().getPhoneNumber());
        assertEquals("123456", request.getValue().getVerifyCode());
    }

    static Stream<Arguments> verificationResults() {
        return Stream.of(
                Arguments.of(true, "PASS", true),
                Arguments.of(true, "UNKNOWN", false), // 调用成功不等于验证码正确。
                Arguments.of(true, null, false),
                Arguments.of(true, "", false),
                Arguments.of(true, "pass", false),
                Arguments.of(true, "FUTURE_RESULT", false),
                Arguments.of(false, "PASS", false),
                Arguments.of(null, "PASS", false));
    }

    @Test
    void missingResponseBodyOrModelDoesNotPass() throws Exception {
        when(client.checkSmsVerifyCodeWithOptions(any(), any())).thenReturn(
                null,
                new CheckSmsVerifyCodeResponse(),
                new CheckSmsVerifyCodeResponse().setBody(new CheckSmsVerifyCodeResponseBody().setSuccess(true)));
        for (int i = 0; i < 3; i++) {
            assertFalse(provider.checkVerifyCode(new PhoneNumber("13800000000"), "123456"));
        }
    }

    @Test
    void sdkFailureDoesNotPass() throws Exception {
        when(client.checkSmsVerifyCodeWithOptions(any(), any())).thenThrow(new Exception("SDK unavailable"));
        assertFalse(provider.checkVerifyCode(new PhoneNumber("13800000000"), "123456"));
    }
}
