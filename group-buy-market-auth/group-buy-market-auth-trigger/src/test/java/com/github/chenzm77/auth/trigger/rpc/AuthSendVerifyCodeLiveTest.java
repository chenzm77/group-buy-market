package com.github.chenzm77.auth.trigger.rpc;

import com.aliyun.dypnsapi20170525.Client;
import com.aliyun.teaopenapi.models.Config;
import com.github.chenzm77.auth.api.v1_0_0.dto.SendVerifyCodeRequestDTO;
import com.github.chenzm77.auth.app.session.AuthApplicationService;
import com.github.chenzm77.auth.domain.service.impl.AuthDomainServiceImpl;
import com.github.chenzm77.auth.infrastructure.adapter.acl.AliyunPnvsSmsVerifyProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

@EnabledIfEnvironmentVariable(named = "AUTH_SMS_LIVE_TEST", matches = "true")
class AuthSendVerifyCodeLiveTest {

    @Test
    void sendsVerifyCodeThroughRpcApplicationDomainAndAliyunProvider() throws Exception {
        Client client = new Client(new Config()
                .setAccessKeyId(requiredEnv("ALIYUN_RAM_ACCESS_KEY_ID"))
                .setAccessKeySecret(requiredEnv("ALIYUN_RAM_ACCESS_KEY_SECRET"))
                .setEndpoint(envOrDefault("ALIYUN_PNVS_ENDPOINT", "dypnsapi.aliyuncs.com")));

        AliyunPnvsSmsVerifyProvider provider = new AliyunPnvsSmsVerifyProvider();
        ReflectionTestUtils.setField(provider, "aliyunPnvsClient", client);
        ReflectionTestUtils.setField(provider, "signName",
                envOrDefault("ALIYUN_PNVS_SIGN_NAME", "恒创联众"));
        ReflectionTestUtils.setField(provider, "templateCode",
                envOrDefault("ALIYUN_PNVS_TEMPLATE_CODE", "100001"));
        ReflectionTestUtils.setField(provider, "templateParam",
                envOrDefault("ALIYUN_PNVS_TEMPLATE_PARAM", "{\"code\":\"##code##\",\"min\":\"5\"}"));

        AuthDomainServiceImpl domainService = new AuthDomainServiceImpl();
        ReflectionTestUtils.setField(domainService, "smsVerifyProvider", provider);

        AuthApplicationService applicationService = new AuthApplicationService();
        ReflectionTestUtils.setField(applicationService, "authDomainService", domainService);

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