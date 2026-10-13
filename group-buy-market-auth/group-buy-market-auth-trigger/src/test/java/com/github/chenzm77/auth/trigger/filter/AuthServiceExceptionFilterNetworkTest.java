package com.github.chenzm77.auth.trigger.filter;

import com.github.chenzm77.common.exception.AppException;

import com.github.chenzm77.common.enums.ErrorCategory;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.rpc.model.ApplicationModel;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.apache.dubbo.rpc.service.GenericService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.Serializable;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 真实 RPC + 项目 SPI Filter：验证归一化先于 Dubbo 内置异常包装，且异步回调生效。 */
class AuthServiceExceptionFilterNetworkTest {

    static { System.setProperty("dubbo.compact.enable", "false"); }

    @ParameterizedTest
    @ValueSource(strings = {"fastjson2", "hessian2"})
    void genericNetworkCallReturnsPlainDataOrThrowsSharedException(String serialization) {
        FrameworkModel framework = new FrameworkModel();
        ApplicationModel providerModel = framework.newApplication();
        ApplicationModel consumerModel = framework.newApplication();
        ServiceConfig<TestRpcService> service = new ServiceConfig<>(providerModel.getDefaultModule());
        ReferenceConfig<GenericService> reference = new ReferenceConfig<>(consumerModel.getDefaultModule());
        try {
            service.setApplication(new ApplicationConfig("exception-test-provider-" + serialization));
            service.setRegistry(new RegistryConfig("N/A"));
            ProtocolConfig protocol = new ProtocolConfig("dubbo", -1);
            protocol.setHost("127.0.0.1");
            protocol.setSerialization(serialization);
            service.setProtocol(protocol);
            service.setScope("remote");
            service.setFilter("authExceptionFilter");
            service.setInterface(TestRpcService.class);
            service.setRef(new TestRpcServiceImpl());
            service.export();

            reference.setApplication(new ApplicationConfig("exception-test-consumer-" + serialization));
            reference.setInterface(TestRpcService.class.getName());
            reference.setGeneric("true");
            reference.setInjvm(false);
            reference.setRetries(0);
            reference.setTimeout(5000);
            reference.setUrl(service.getExportedUrls().getFirst().toFullString());
            GenericService client = reference.get();

            Object success = client.$invoke("query", new String[0], new Object[0]);
            assertInstanceOf(Map.class, success);
            assertEquals("plain DTO", ((Map<?, ?>) success).get("message"));
            assertFalse(((Map<?, ?>) success).containsKey("success"));

            AppException error = assertThrows(AppException.class,
                    () -> client.$invoke("reject", new String[0], new Object[0]));
            assertEquals(AppException.class, error.getClass());
            assertEquals("3001", error.getCode());
            assertEquals("库存不足", error.getInfo());
            assertEquals("库存不足", error.getMessage());
            assertEquals(ErrorCategory.CONFLICT, error.getCategory());

            AppException crash = assertThrows(AppException.class,
                    () -> client.$invoke("crash", new String[0], new Object[0]));
            assertEquals("500", crash.getCode());
            assertEquals(ErrorCategory.INTERNAL, crash.getCategory());
            assertFalse(crash.getInfo().contains("secret"));

            AppException timeout = assertThrows(AppException.class,
                    () -> client.$invoke("databaseTimeout", new String[0], new Object[0]));
            assertEquals("501", timeout.getCode());
            assertEquals(ErrorCategory.UNAVAILABLE, timeout.getCategory());
        } finally {
            reference.destroy();
            service.unexport();
            framework.destroy();
        }
    }

    public interface TestRpcService {
        Reply query() throws AppException;
        Reply reject() throws AppException;
        Reply crash() throws AppException;
        Reply databaseTimeout() throws AppException;
    }

    public static class TestRpcServiceImpl implements TestRpcService {
        @Override
        public Reply query() {
            return new Reply("plain DTO");
        }

        @Override
        public Reply reject() {
            throw new AppException("3001", "库存不足", ErrorCategory.CONFLICT);
        }

        @Override
        public Reply crash() {
            throw new IllegalStateException("secret implementation detail");
        }

        @Override
        public Reply databaseTimeout() {
            throw new IllegalStateException(new org.springframework.dao.QueryTimeoutException("secret SQL"));
        }
    }

    public static class Reply implements Serializable {
        private static final long serialVersionUID = 1L;
        private String message;

        public Reply() { }
        public Reply(String message) { this.message = message; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
    }
}
