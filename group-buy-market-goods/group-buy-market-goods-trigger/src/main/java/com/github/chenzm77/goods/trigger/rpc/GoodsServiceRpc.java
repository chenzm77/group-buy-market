package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.goods.api.dto.*;
import com.github.chenzm77.goods.app.service.GoodsApplicationService;
import com.github.chenzm77.goods.trigger.context.RpcUserContext;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class GoodsServiceRpc implements IGoodsService {

    @Resource
    private GoodsApplicationService goodsApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public ProductDetailDTO queryProductDetail(ProductDetailRequestDTO request) {
        // 用户身份来自网关透传的受信 RPC 上下文，不能相信请求 DTO 自报 userId。
        return goodsApplicationService.queryProductDetail(rpcUserContext.getUserId(), request.getSpuId());
    }

    @Override
    public ProductIndexSnapshotDTO queryProductIndexSnapshot(ProductIndexSnapshotRequestDTO request) {
        return goodsApplicationService.queryProductIndexSnapshot(request.getSpuId());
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
        goodsApplicationService.deleteSpu(request.getId());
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
        goodsApplicationService.deleteSku(request.getId(), request.getSpuId());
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
        goodsApplicationService.deleteActivity(request.getId(), request.getSpuId());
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
    public void deleteActivityItem(IdCommandDTO request) {
        goodsApplicationService.deleteActivityItem(request.getId(), request.getSpuId());
    }
}
