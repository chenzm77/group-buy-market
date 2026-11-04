package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.goods.api.dto.*;
import com.github.chenzm77.goods.app.service.GoodsApplicationService;
import com.github.chenzm77.goods.trigger.context.RpcUserContext;
import io.opentelemetry.context.Context;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.dubbo.rpc.AsyncContext;
import org.apache.dubbo.rpc.RpcContext;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

@DubboService(version = "1.0.0", filter = {"-opentelemetryserver", "goodsServerTracing"})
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
                goodsApplicationService.queryProductDetailAsync(userId, request.getSpuId())
                        .thenApply(requestContext.wrapFunction(GoodsRpcAssembler::toDetailDTO));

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
        return GoodsRpcAssembler.toIndexSnapshotDTO(goodsApplicationService.queryProductIndexSnapshot(request.getSpuId()));
    }

    @Override
    public Long createSpu(CreateSpuCommandDTO request) {
        return goodsApplicationService.createSpu(GoodsRpcAssembler.toCreateSpu(request));
    }

    @Override
    public void updateSpu(UpdateSpuCommandDTO request) {
        goodsApplicationService.updateSpu(GoodsRpcAssembler.toUpdateSpu(request));
    }

    @Override
    public void replaceSpuSpecs(ReplaceSpuSpecsCommandDTO request) {
        goodsApplicationService.replaceSpuSpecs(request.getSpuId(), GoodsRpcAssembler.toSpecKeys(request.getSpecKeys()));
    }

    @Override
    public void deleteSpu(IdCommandDTO request) {
        goodsApplicationService.deleteSpu(request.getId());
    }

    @Override
    public Long createSku(CreateSkuCommandDTO request) {
        return goodsApplicationService.createSku(GoodsRpcAssembler.toCreateSku(request), request.getSpecValueIds());
    }

    @Override
    public void updateSku(UpdateSkuCommandDTO request) {
        goodsApplicationService.updateSku(GoodsRpcAssembler.toUpdateSku(request));
    }

    @Override
    public void deleteSku(IdCommandDTO request) {
        goodsApplicationService.deleteSku(request.getId(), request.getSpuId());
    }

    @Override
    public void createActivity(ActivityCommandDTO request) {
        goodsApplicationService.createActivity(GoodsRpcAssembler.toActivity(request));
    }

    @Override
    public void updateActivity(ActivityCommandDTO request) {
        goodsApplicationService.updateActivity(GoodsRpcAssembler.toActivity(request));
    }

    @Override
    public void deleteActivity(IdCommandDTO request) {
        goodsApplicationService.deleteActivity(request.getId(), request.getSpuId());
    }

    @Override
    public void createActivityItem(ActivityItemCommandDTO request) {
        goodsApplicationService.createActivityItem(GoodsRpcAssembler.toActivityItem(request), request.getSpuId());
    }

    @Override
    public void updateActivityItem(ActivityItemCommandDTO request) {
        goodsApplicationService.updateActivityItem(GoodsRpcAssembler.toActivityItem(request), request.getSpuId());
    }

    @Override
    public void deleteActivityItem(ActivityItemCommandDTO request) {
        goodsApplicationService.deleteActivityItem(request.getActivityId(), request.getSkuId(), request.getSpuId());
    }
}
