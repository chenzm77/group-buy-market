package com.github.chenzm77.order.app.process.model;

import com.github.chenzm77.order.api.v1_0_0.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.v1_0_0.dto.CreateOrderItemDTO;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 规范化下单请求：校验空值/枚举、按 skuId 合并（Math.addExact）、排序、拼团参数校验。
 * 不可变语义（防御性复制）；Java 8 不使用 record。
 */
public class NormalizedOrderRequest {

    private final String requestId;
    private final Long userId;
    private final Long spuId;
    private final List<CreateOrderItemDTO> items;
    private final Long expectedPayableAmount;
    private final Long addressId;
    private final String orderType;
    private final Long activityId;
    private final Long teamId;
    private final String groupAction;
    private final Long userCouponId;

    private NormalizedOrderRequest(String requestId, Long userId, Long spuId, List<CreateOrderItemDTO> items,
                                   Long expectedPayableAmount, Long addressId, String orderType, Long activityId,
                                   Long teamId, String groupAction, Long userCouponId) {
        this.requestId = requestId;
        this.userId = userId;
        this.spuId = spuId;
        this.items = items;
        this.expectedPayableAmount = expectedPayableAmount;
        this.addressId = addressId;
        this.orderType = orderType;
        this.activityId = activityId;
        this.teamId = teamId;
        this.groupAction = groupAction;
        this.userCouponId = userCouponId;
    }

    public static NormalizedOrderRequest normalize(CreateOrderCommandDTO request, Long userId) {
        if (request == null || request.getRequestId() == null || request.getRequestId().trim().isEmpty()) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "requestId 必填",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        String requestId = request.getRequestId().trim();
        if (requestId.length() > 64) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "requestId 过长",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        if (request.getSpuId() == null || request.getAddressId() == null || userId == null) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "spuId/addressId/userId 必填",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "items 不能为空",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        // 按 skuId 分组合并，Math.addExact 防溢出
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (CreateOrderItemDTO item : request.getItems()) {
            if (item == null || item.getSkuId() == null || item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new AppException(
                        ResponseCode.INVALID_PARAMETER.getCode(),
                        "skuId/数量非法",
                        ResponseCode.INVALID_PARAMETER.getCategory());
            }
            int qty = item.getQuantity();
            if (merged.containsKey(item.getSkuId())) {
                qty = Math.addExact(merged.get(item.getSkuId()), item.getQuantity());
            }
            merged.put(item.getSkuId(), qty);
        }
        List<CreateOrderItemDTO> items = new ArrayList<>();
        merged.forEach((skuId, qty) -> items.add(CreateOrderItemDTO.builder().skuId(skuId).quantity(qty).build()));
        items.sort(Comparator.comparing(CreateOrderItemDTO::getSkuId));

        String orderType = request.getOrderType();
        if (!Constants.OrderType.NORMAL.equals(orderType) && !Constants.OrderType.GROUP_BUY.equals(orderType)) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "未知订单类型",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        Long activityId = request.getActivityId();
        Long teamId = request.getTeamId();
        String groupAction = request.getGroupAction();
        if (Constants.OrderType.NORMAL.equals(orderType)) {
            // NORMAL 拒绝矛盾的拼团参数
            if (activityId != null || teamId != null || groupAction != null) {
                throw new AppException(
                        ResponseCode.INVALID_PARAMETER.getCode(),
                        "普通订单携带拼团参数",
                        ResponseCode.INVALID_PARAMETER.getCategory());
            }
        } else {
            if (activityId == null) {
                throw new AppException(
                        ResponseCode.INVALID_PARAMETER.getCode(),
                        "拼团订单 activityId 必填",
                        ResponseCode.INVALID_PARAMETER.getCategory());
            }
            if (Constants.GroupAction.OPEN_TEAM.equals(groupAction)) {
                if (teamId != null) {
                    throw new AppException(
                            ResponseCode.INVALID_PARAMETER.getCode(),
                            "开团 teamId 必须为空",
                            ResponseCode.INVALID_PARAMETER.getCategory());
                }
            } else if (Constants.GroupAction.JOIN_TEAM.equals(groupAction)) {
                if (teamId == null) {
                    throw new AppException(
                            ResponseCode.INVALID_PARAMETER.getCode(),
                            "参团 teamId 必填",
                            ResponseCode.INVALID_PARAMETER.getCategory());
                }
            } else {
                throw new AppException(
                        ResponseCode.INVALID_PARAMETER.getCode(),
                        "未知 groupAction",
                        ResponseCode.INVALID_PARAMETER.getCategory());
            }
        }
        return new NormalizedOrderRequest(requestId, userId, request.getSpuId(),
                Collections.unmodifiableList(items), request.getExpectedPayableAmount(), request.getAddressId(),
                orderType, activityId, teamId, groupAction, request.getUserCouponId());
    }

    public String getRequestId() {
        return requestId;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getSpuId() {
        return spuId;
    }

    public List<CreateOrderItemDTO> getItems() {
        return items;
    }

    public Long getExpectedPayableAmount() {
        return expectedPayableAmount;
    }

    public Long getAddressId() {
        return addressId;
    }

    public String getOrderType() {
        return orderType;
    }

    public Long getActivityId() {
        return activityId;
    }

    public Long getTeamId() {
        return teamId;
    }

    public String getGroupAction() {
        return groupAction;
    }

    public Long getUserCouponId() {
        return userCouponId;
    }
}
