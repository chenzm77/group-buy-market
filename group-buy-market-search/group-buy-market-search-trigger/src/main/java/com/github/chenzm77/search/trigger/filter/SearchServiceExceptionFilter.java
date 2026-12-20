package com.github.chenzm77.search.trigger.filter;

import com.github.chenzm77.search.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.QueryTimeoutException;

import java.net.ConnectException;
import java.sql.SQLTransientConnectionException;
import java.util.concurrent.TimeoutException;

/** RPC 边界：保留公共业务异常；未知故障记录原始日志后转换为安全的公共异常。 */
@Slf4j
@Activate(group = CommonConstants.PROVIDER, order = 10000)
public class SearchServiceExceptionFilter implements Filter, Filter.Listener {

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        try {
            // 响应可能尚未完成；异常归一化放在 onResponse，而不是这里读取 hasException。
            return invoker.invoke(invocation);
        } catch (RuntimeException error) {
            return AsyncRpcResult.newDefaultAsyncResult(normalize(error, invocation), invocation);
        }
    }

    @Override
    public void onResponse(Result result, Invoker<?> invoker, Invocation invocation) {
        if (result.hasException()) {
            result.setException(normalize(result.getException(), invocation));
        }
    }

    @Override
    public void onError(Throwable error, Invoker<?> invoker, Invocation invocation) {
        // 框架/传输层失败不是业务响应；不伪造业务成功，由调用方处理 RpcException。
        log.error("RPC response failed: service={}, method={}",
                invocation.getServiceName(), invocation.getMethodName(), error);
    }

    private AppException normalize(Throwable error, Invocation invocation) {
        while ((error instanceof java.util.concurrent.CompletionException
                || error instanceof java.util.concurrent.ExecutionException) && error.getCause() != null) {
            error = error.getCause();
        }
        if (error instanceof AppException) return (AppException) error;
        log.error("Provider system exception: service={}, method={}",
                invocation.getServiceName(), invocation.getMethodName(), error);
        ResponseCode code = classify(error);
        return new AppException(code.getCode(), code.getInfo(), code.getCategory());
    }

    private ResponseCode classify(Throwable error) {
        if (hasCause(error, QueryTimeoutException.class)) return ResponseCode.DB_QUERY_TIMEOUT;
        if (hasCause(error, DuplicateKeyException.class)) return ResponseCode.DUPLICATE_KEY;
        if (hasCause(error, SQLTransientConnectionException.class)) return ResponseCode.DB_CONNECTION_BUSY;
        if (hasCause(error, TimeoutException.class)) return ResponseCode.RPC_TIMEOUT;
        if (error instanceof RpcException) {
            return ((RpcException) error).isTimeout()
                    ? ResponseCode.RPC_TIMEOUT : ResponseCode.RPC_UNAVAILABLE;
        }
        if (hasCause(error, ConnectException.class)) return ResponseCode.RPC_UNAVAILABLE;
        return ResponseCode.SYSTEM_INTERNAL_ERROR;
    }

    private boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (type.isInstance(current)) return true;
        }
        return false;
    }
}
