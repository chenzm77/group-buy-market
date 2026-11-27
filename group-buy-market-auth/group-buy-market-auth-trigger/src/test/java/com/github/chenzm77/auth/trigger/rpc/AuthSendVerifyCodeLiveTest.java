package com.github.chenzm77.auth.trigger.rpc;

import com.github.chenzm77.auth.api.dto.SendVerifyCodeRequestDTO;
import com.github.chenzm77.auth.app.session.AuthApplicationService;
import com.github.chenzm77.auth.infrastructure.adapter.acl.aliyun.AliyunPnvsConfig;
import com.github.chenzm77.auth.infrastructure.adapter.acl.aliyun.AliyunPnvsProperties;
import com.github.chenzm77.auth.infrastructure.adapter.acl.aliyun.AliyunPnvsSmsVerifyProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

@EnabledIfEnvironmentVariable(named = "AUTH_SMS_LIVE_TEST", matches = "true")
class AuthSendVerifyCodeLiveTest {

    @Test
    void sendsVerifyCodeThroughRpcApplicationAndAliyunProvider() throws Exception {
        AliyunPnvsProperties properties = new AliyunPnvsProperties();
        properties.setAccessKeyId(requiredEnv("ALIYUN_RAM_ACCESS_KEY_ID"));
        properties.setAccessKeySecret(requiredEnv("ALIYUN_RAM_ACCESS_KEY_SECRET"));
        properties.setEndpoint(envOrDefault("ALIYUN_PNVS_ENDPOINT", "dypnsapi.aliyuncs.com"));
        properties.setSignName(envOrDefault("ALIYUN_PNVS_SIGN_NAME", "恒创联众"));
        properties.setTemplateCode(envOrDefault("ALIYUN_PNVS_TEMPLATE_CODE", "100001"));
        properties.setTemplateParam(
                envOrDefault("ALIYUN_PNVS_TEMPLATE_PARAM", "{\"code\":\"##code##\",\"min\":\"5\"}"));
        var client = new AliyunPnvsConfig().aliyunPnvsClient(properties);
        AliyunPnvsSmsVerifyProvider provider = new AliyunPnvsSmsVerifyProvider(client, properties);

        AuthApplicationService applicationService = new AuthApplicationService(null, provider, null, null);

        AuthServiceRpc rpc = new AuthServiceRpc();
        ReflectionTestUtils.setField(rpc, "authApplicationService", applicationService);

        SendVerifyCodeRequestDTO request = SendVerifyCodeRequestDTO.builder()
                .phone(requiredEnv("AUTH_SMS_TEST_PHONE"))
                .build();
        assertDoesNotThrow(() -> rpc.sendVerifyCode(request));
    }

    private String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalStateException("Missing environment variable: " + name);
        }
        return value;
    }

    private String envOrDefault(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.trim().isEmpty() ? defaultValue : value;
    }
}
