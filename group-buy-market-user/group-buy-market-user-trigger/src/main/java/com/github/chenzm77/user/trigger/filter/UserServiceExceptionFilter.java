package com.github.chenzm77.user.trigger.filter;

import com.github.chenzm77.user.types.enums.ResponseCode;
import com.github.chenzm77.user.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.QueryTimeoutException;

import java.net.ConnectException;
import java.sql.SQLException;

/**
 * Dubbo Provider 异常过滤器。
 * AppException 原样透出，系统异常统一包装为 AppException 并保留原始日志。
 */
@Slf4j
@Activate(group = CommonConstants.PROVIDER)
public class UserServiceExceptionFilter implements Filter {

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        Result result = invoker.invoke(invocation);
        if (result.hasException()) {
            Throwable t = result.getException();
            if (t instanceof AppException) {
                return result; // 原样透出
            }
            // 包装系统异常
            AppException wrapped = wrapSystemException(t);
            log.error("Dubbo provider system exception: service={}, method={}",
                    invocation.getServiceName(), invocation.getMethodName(), t);
            result.setException(wrapped);
        }
        return result;
    }

    private AppException wrapSystemException(Throwable t) {
        if (t instanceof QueryTimeoutException) {
            return new AppException(ResponseCode.DB_QUERY_TIMEOUT);
        }
        if (t instanceof DuplicateKeyException) {
            return new AppException(ResponseCode.DUPLICATE_KEY);
        }
        if (t instanceof RpcException) {
            // 下游 RPC 异常
            Throwable cause = t.getCause();
            if (cause instanceof java.util.concurrent.TimeoutException) {
                return new AppException(ResponseCode.RPC_TIMEOUT);
            }
            return new AppException(ResponseCode.RPC_TIMEOUT);
        }
        if (t instanceof SQLException || t instanceof ConnectException) {
            return new AppException(ResponseCode.DB_CONNECTION_BUSY);
        }
        return new AppException(ResponseCode.SYSTEM_ERROR);
    }
}