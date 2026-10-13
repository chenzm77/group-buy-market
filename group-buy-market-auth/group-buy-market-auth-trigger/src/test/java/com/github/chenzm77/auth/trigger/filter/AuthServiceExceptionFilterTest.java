package com.github.chenzm77.auth.trigger.filter;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthServiceExceptionFilterTest {

    private final AuthServiceExceptionFilter filter = new AuthServiceExceptionFilter();

    @Test
    void keepsBusinessExceptionUnchanged() {
        AppException original = new AppException(
                ResponseCode.VERIFY_CODE_ERROR.getCode(),
                ResponseCode.VERIFY_CODE_ERROR.getInfo(),
                ResponseCode.VERIFY_CODE_ERROR.getCategory());

        AppException actual = invokeWith(original);

        assertSame(original, actual);
        assertEquals(ResponseCode.VERIFY_CODE_ERROR.getCode(), actual.getCode());
        assertEquals(ErrorCategory.INVALID_ARGUMENT, actual.getCategory());
    }

    @Test
    void mapsNestedQueryTimeoutToUnavailable() {
        AppException actual = invokeWith(new IllegalStateException(new QueryTimeoutException("timeout")));

        assertEquals(ResponseCode.DB_QUERY_TIMEOUT.getCode(), actual.getCode());
        assertEquals(ErrorCategory.UNAVAILABLE, actual.getCategory());
    }

    @Test
    void mapsUnknownFailureToInternal() {
        AppException actual = invokeWith(new IllegalStateException("unexpected"));

        assertEquals(ResponseCode.SYSTEM_ERROR.getCode(), actual.getCode());
        assertEquals(ErrorCategory.INTERNAL, actual.getCategory());
    }

    @SuppressWarnings("unchecked")
    private AppException invokeWith(Throwable throwable) {
        Invoker<Object> invoker = mock(Invoker.class);
        Invocation invocation = mock(Invocation.class);
        when(invoker.invoke(invocation)).thenReturn(new AppResponse(throwable));

        Result result = filter.invoke(invoker, invocation);
        filter.onResponse(result, invoker, invocation);
        return (AppException) result.getException();
    }
}
