package com.github.chenzm77.media.trigger.filter;

import com.github.chenzm77.media.types.enums.ResponseCode;
import com.github.chenzm77.media.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcException;
import org.springframework.dao.DuplicateKeyException;

@Slf4j
@Activate(group = CommonConstants.PROVIDER)
public class MediaServiceExceptionFilter implements Filter {
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        Result result = invoker.invoke(invocation);
        if (!result.hasException()) return result;
        Throwable throwable = result.getException();
        if (throwable instanceof AppException) return result;
        log.error("Media provider system exception: service={}, method={}",
                invocation.getServiceName(), invocation.getMethodName(), throwable);
        result.setException(new AppException(
                hasCause(throwable, DuplicateKeyException.class)
                        ? ResponseCode.DUPLICATE_ASSET : ResponseCode.SYSTEM_ERROR));
        return result;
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