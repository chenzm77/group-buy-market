package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.common.exception.AppException;
import io.opentelemetry.context.Context;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcException;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

final class DubboAsyncCall {

    private DubboAsyncCall() {}

    static <T, R> CompletableFuture<R> invoke(Callable<T> request, Function<T, R> toResult) {
        Context traceContext = Context.current();
        return RpcContext.getServiceContext().asyncCall(request)
                .exceptionallyCompose(error -> {
                    // Dubbo asyncCall 会用 RpcException 包装调用入口同步抛出的异常。
                    if (error instanceof RpcException && error.getCause() instanceof AppException businessError) {
                        return CompletableFuture.failedFuture(businessError);
                    }
                    return CompletableFuture.failedFuture(error);
                })
                .thenApply(traceContext.wrapFunction(toResult));
    }
}
