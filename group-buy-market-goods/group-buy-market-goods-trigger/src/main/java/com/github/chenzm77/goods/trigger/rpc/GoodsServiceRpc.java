package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.goods.api.v1_0_0.IGoodsService;
import com.github.chenzm77.goods.api.v1_0_0.dto.*;
import com.github.chenzm77.goods.app.service.GoodsApplicationService;
import com.github.chenzm77.goods.trigger.context.RpcUserContext;
import io.opentelemetry.context.Context;
import jakarta.annotation.Resource;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.goods.trigger.Application;
import org.apache.dubbo.rpc.AsyncContext;
import org.apache.dubbo.rpc.RpcContext;

@DubboService(version = Application.SERVICE_VERSION, filter = {"-opentelemetryserver", "goodsServerTracing"})
public class GoodsServiceRpc implements IGoodsService {

    @Resource
    private GoodsApplicationService goodsApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public ProductDetailDTO queryProductDetail(ProductDetailRequestDTO request) {
        // 用户身份来自网关透传的受信 RPC 上下文，不能相信请求 DTO 自报 userId。
        Long userId = rpcUserContext.getUserId();
        Context requestContext = Context.current();
        CompletableFuture<ProductDetailDTO> detail =
                goodsApplicationService.queryProductDetailAsync(userId, request);

        // API 仍返回 DTO。Dubbo 等待 write 的实际结果，当前业务线程可以先返回。
        AsyncContext asyncContext = RpcContext.startAsync();
        detail.whenComplete(requestContext.wrapConsumer((result, error) ->
                asyncContext.write(error == null ? result : unwrapCompletionException(error))));
        return null;
    }

    private Throwable unwrapCompletionException(Throwable error) {
        while (error instanceof CompletionException && error.getCause() != null) {
            error = error.getCause();
        }
        // 保留 AppException 本身，让现有异常 Filter 识别业务 code/category。
        return error;
    }

    @Override
    public ProductIndexSnapshotDTO queryProductIndexSnapshot(ProductIndexSnapshotRequestDTO request) {
        return goodsApplicationService.queryProductIndexSnapshot(request);
    }

    @Override
    public Long createSpu(CreateSpuCommandDTO request) {
        return goodsApplicationService.createSpu(request);
    }

    @Override
    public void updateSpu(UpdateSpuCommandDTO request) {
        goodsApplicationService.updateSpu(request);
    }

    @Override
    public void replaceSpuSpecs(ReplaceSpuSpecsCommandDTO request) {
        goodsApplicationService.replaceSpuSpecs(request);
    }

    @Override
    public void deleteSpu(IdCommandDTO request) {
        goodsApplicationService.deleteSpu(request);
    }

    @Override
    public Long createSku(CreateSkuCommandDTO request) {
        return goodsApplicationService.createSku(request);
    }

    @Override
    public void updateSku(UpdateSkuCommandDTO request) {
        goodsApplicationService.updateSku(request);
    }

    @Override
    public void deleteSku(IdCommandDTO request) {
        goodsApplicationService.deleteSku(request);
    }

    @Override
    public void createActivity(ActivityCommandDTO request) {
        goodsApplicationService.createActivity(request);
    }

    @Override
    public void updateActivity(ActivityCommandDTO request) {
        goodsApplicationService.updateActivity(request);
    }

    @Override
    public void deleteActivity(IdCommandDTO request) {
        goodsApplicationService.deleteActivity(request);
    }

    @Override
    public void createActivityItem(ActivityItemCommandDTO request) {
        goodsApplicationService.createActivityItem(request);
    }

    @Override
    public void updateActivityItem(ActivityItemCommandDTO request) {
        goodsApplicationService.updateActivityItem(request);
    }

    @Override
    public void deleteActivityItem(ActivityItemCommandDTO request) {
        goodsApplicationService.deleteActivityItem(request);
    }
}
