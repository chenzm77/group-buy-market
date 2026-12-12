package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.goods.api.dto.*;
import com.github.chenzm77.goods.app.service.GoodsApplicationService;
import com.github.chenzm77.goods.trigger.Application;
import com.github.chenzm77.goods.trigger.context.RpcUserContext;
import io.opentelemetry.context.Context;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.dubbo.rpc.RpcContext;

import java.util.HashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

@DubboService(version = Application.SERVICE_VERSION, filter = {"-opentelemetryserver", "goodsServerTracing"})
public class GoodsServiceRpc implements IGoodsService {

    @Resource
    private GoodsApplicationService goodsApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public CompletableFuture<ProductDetailDTO> queryProductDetail(ProductDetailRequestDTO request) {
        // 用户身份来自网关透传的受信 RPC 上下文，不能相信请求 DTO 自报 userId。
        Long userId = rpcUserContext.getUserId();
        var attachments = new HashMap<>(RpcContext.getServerAttachment().getObjectAttachments());
        var serviceContext = RpcContext.storeServiceContext();
        // 缓存等待和 JDBC 读取在虚拟线程进行；后续 RPC 沿用入站身份和追踪上下文。
        return CompletableFuture.supplyAsync(Context.current().wrapSupplier(() -> {
            RpcContext.restoreServiceContext(serviceContext);
            RpcContext.getServerAttachment().setObjectAttachments(attachments);
            try {
                return goodsApplicationService.queryProductDetailAsync(userId, request);
            } finally {
                RpcContext.removeContext();
            }
        }), Thread::startVirtualThread).thenCompose(Function.identity());
    }

    @Override
    public OrderProductDTO queryOrderProduct(OrderProductRequestDTO request) {
        return goodsApplicationService.queryOrderProduct(request);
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
    public Long createActivity(ActivityCommandDTO request) {
        return goodsApplicationService.createActivity(request);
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

    @Override
    public ProductDetailDTO previewProduct(ProductDetailRequestDTO request) {
        return goodsApplicationService.previewProduct(request);
    }
}
