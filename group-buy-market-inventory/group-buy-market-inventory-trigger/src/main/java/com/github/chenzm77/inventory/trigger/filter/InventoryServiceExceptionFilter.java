package com.github.chenzm77.inventory.trigger.filter;

import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.inventory.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.QueryTimeoutException;

import java.net.ConnectException;
import java.sql.SQLException;

@Slf4j
@Activate(group = CommonConstants.PROVIDER)
public class InventoryServiceExceptionFilter implements Filter {

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        Result result = invoker.invoke(invocation);
        if (result.hasException()) {
            Throwable t = result.getException();
            if (t instanceof AppException) return result;
            AppException wrapped = wrap(t);
            log.error("Inventory provider system exception: service={}, method={}",
                    invocation.getServiceName(), invocation.getMethodName(), t);
            result.setException(wrapped);
        }
        return result;
    }

    private AppException wrap(Throwable t) {
        if (t instanceof QueryTimeoutException)
            return new AppException(ResponseCode.DB_QUERY_TIMEOUT);
        if (t instanceof DuplicateKeyException)
            return new AppException(ResponseCode.DUPLICATE_KEY);
        if (t instanceof RpcException) {
            if (t.getCause() instanceof java.util.concurrent.TimeoutException)
                return new AppException(ResponseCode.RPC_TIMEOUT);
            return new AppException(ResponseCode.RPC_TIMEOUT);
        }
        if (t instanceof SQLException || t instanceof ConnectException)
            return new AppException(ResponseCode.DB_CONNECTION_BUSY);
        return new AppException(ResponseCode.SYSTEM_INTERNAL_ERROR);
    }
}
