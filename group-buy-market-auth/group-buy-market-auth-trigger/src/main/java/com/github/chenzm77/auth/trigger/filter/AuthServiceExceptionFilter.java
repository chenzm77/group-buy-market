package com.github.chenzm77.auth.trigger.filter;

import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.auth.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.QueryTimeoutException;

import java.net.ConnectException;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.concurrent.TimeoutException;

@Slf4j
@Activate(group = CommonConstants.PROVIDER)
public class AuthServiceExceptionFilter implements Filter {

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        Result result = invoker.invoke(invocation);
        if (result.hasException()) {
            Throwable t = result.getException();
            if (t instanceof AppException)
                return result;
            AppException wrapped = wrap(t);
            log.error("Auth provider system exception: service={}, method={}",
                    invocation.getServiceName(), invocation.getMethodName(), t);
            result.setException(wrapped);
        }
        return result;
    }

    private AppException wrap(Throwable t) {
        if (hasCause(t, QueryTimeoutException.class))
            return new AppException(ResponseCode.DB_QUERY_TIMEOUT);
        if (hasCause(t, DuplicateKeyException.class))
            return new AppException(ResponseCode.DUPLICATE_KEY);
        if (t instanceof RpcException) {
            if (((RpcException) t).isTimeout() || hasCause(t, TimeoutException.class))
                return new AppException(ResponseCode.RPC_TIMEOUT);
            return new AppException(ResponseCode.RPC_UNAVAILABLE);
        }
        if (hasCause(t, SQLTransientConnectionException.class))
            return new AppException(ResponseCode.DB_CONNECTION_BUSY);
        if (hasCause(t, ConnectException.class))
            return new AppException(ResponseCode.RPC_UNAVAILABLE);
        if (hasCause(t, SQLException.class))
            return new AppException(ResponseCode.SYSTEM_ERROR);
        return new AppException(ResponseCode.SYSTEM_ERROR);
    }

    private boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        Throwable current = throwable;
        while (current != null) {
            if (type.isInstance(current)) return true;
            current = current.getCause();
        }
        return false;
    }
}