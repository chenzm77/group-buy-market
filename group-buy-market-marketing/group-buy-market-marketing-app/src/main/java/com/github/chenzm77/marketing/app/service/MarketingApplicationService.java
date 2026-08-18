package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.api.dto.*;
import com.github.chenzm77.marketing.app.message.ReleaseCouponCommand;
import com.github.chenzm77.marketing.app.message.RestoreCouponCommand;
import com.github.chenzm77.marketing.app.message.UseCouponCommand;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.service.MarketingDomainService;
import com.github.chenzm77.marketing.domain.service.model.CouponPriceResult;
import com.github.chenzm77.marketing.domain.service.model.SpuPriceContext;
import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import com.github.chenzm77.marketing.types.exception.AppException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class MarketingApplicationService {

    @Resource
    private MarketingDomainService marketingDomainService;

    public List<AvailableCouponDTO> queryAvailableCoupons(Long userId, Long spuId) {
        List<UserCoupon> coupons = marketingDomainService.findAvailableCoupons(userId, spuId);
        if (coupons == null) {
            return Collections.emptyList();
        }
        return coupons.stream()
                .filter(UserCoupon::isAvailable)
                .map(c -> AvailableCouponDTO.builder()
                        .userCouponId(c.getUserCouponId()).templateId(c.getTemplateId())
                        .spuId(c.getSpuId()).discountAmount(c.getDiscountAmountSnapshot())
                        .validUntil(c.getValidUntil()).build())
                .collect(Collectors.toList());
    }

    public List<CouponPriceResultDTO> batchQueryBestCouponPrice(Long userId, List<SpuPriceContextDTO> contexts) {
        if (contexts == null || contexts.isEmpty()) {
            return Collections.emptyList();
        }
        List<SpuPriceContext> ctx = contexts.stream()
                .map(c -> SpuPriceContext.builder()
                        .spuId(c.getSpuId()).normalMinPrice(c.getNormalMinPrice())
                        .groupMinPrice(c.getGroupMinPrice()).build())
                .collect(Collectors.toList());
        return marketingDomainService.batchQueryBestCouponPrice(userId, ctx).stream()
                .map(this::toPriceResultDTO)
                .collect(Collectors.toList());
    }

    public CouponPreviewDTO previewCoupon(PreviewCouponRequestDTO request) {
        Long discount = marketingDomainService.previewCoupon(
                request.getUserId(), request.getUserCouponId(), request.getSpuId(), request.getBaseAmount());
        return CouponPreviewDTO.builder()
                .userCouponId(request.getUserCouponId()).spuId(request.getSpuId())
                .discountAmount(discount).available(true)
                .build();
    }

    @Transactional
    public DrawResponseDTO draw(DrawRequestDTO request) {
        DrawRecord r = marketingDomainService.draw(request.getRequestId(), request.getUserId(), request.getLotteryActivityId());
        return DrawResponseDTO.builder()
                .drawId(r.getDrawId()).result(r.getResult()).prizeId(r.getPrizeId())
                .prizeType(r.getResult()).userCouponId(r.getUserCouponId()).build();
    }

    // ===================== TCC 创建链路（orderId 幂等；Confirm/Cancel 走 MQ 决策事件） =====================

    @Resource
    private OrderCouponRepository orderCouponRepository;

    @Resource
    private UserCouponRepository userCouponRepository;

    /** 券 Try：orderId 幂等；UserCoupon AVAILABLE→RESERVING 同事务，优惠必须等于 expectedDiscountAmount */
    @Transactional
    public TryReserveOrderCouponResponseDTO tryReserveOrderCoupon(TryReserveOrderCouponRequestDTO request) {
        if (request == null || request.getOrderId() == null || request.getUserCouponId() == null) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "orderId/userCouponId 必填");
        }
        String fingerprint = couponFingerprint(request.getUserId(), request.getUserCouponId(),
                request.getSpuId(), request.getBaseAmount(), request.getExpectedDiscountAmount());

        OrderCoupon existing = orderCouponRepository.findByOrderIdForUpdate(request.getOrderId());
        if (existing != null) {
            if (existing.isCreationCancelled()) {
                throw new AppException(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                        "订单创建已取消（墓碑），拒绝迟到券 Try orderId=" + request.getOrderId());
            }
            if (!Objects.equals(existing.getResourceFingerprint(), fingerprint)) {
                throw new AppException(ResponseCode.COUPON_RESERVATION_CONFLICT.getCode(),
                        "同一 orderId 不同券参数 orderId=" + request.getOrderId());
            }
            if (existing.isReleased() || existing.isRestored()) {
                throw new AppException(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                        "券分支已经释放/恢复，不能重新声明 Try 成功 orderId=" + request.getOrderId());
            }
            return TryReserveOrderCouponResponseDTO.builder()
                    .orderId(request.getOrderId()).userCouponId(existing.getUserCouponId())
                    .discountAmount(existing.getDiscountAmountSnapshot()).status(existing.getStatus()).build();
        }

        UserCoupon uc = userCouponRepository.findByIdForUpdate(request.getUserCouponId());
        if (uc == null || !Objects.equals(uc.getUserId(), request.getUserId())
                || !Objects.equals(uc.getSpuId(), request.getSpuId())) {
            throw new AppException(ResponseCode.COUPON_NOT_FOUND.getCode(), "券不存在/不匹配");
        }
        if (!uc.isAvailable()) {
            throw new AppException(ResponseCode.COUPON_STATUS_INVALID.getCode(), "券不可用");
        }
        if (!uc.isEffective()) {
            throw new AppException(ResponseCode.COUPON_EXPIRED.getCode(), "券已过期");
        }
        if (!Objects.equals(uc.getDiscountAmountSnapshot(), request.getExpectedDiscountAmount())) {
            throw new AppException(ResponseCode.COUPON_STATUS_INVALID.getCode(), "券优惠与冻结报价不符");
        }
        int reserved = userCouponRepository.reserveByOrderIdCas(uc.getUserCouponId(),
                request.getOrderId(), uc.getVersion());
        if (reserved != 1) {
            UserCoupon winner = userCouponRepository.findByIdForUpdate(request.getUserCouponId());
            if (winner != null && Objects.equals(winner.getReservationOrderId(), request.getOrderId())) {
                // 已由本订单预留：重读 OrderCoupon 幂等
                OrderCoupon woc = orderCouponRepository.findByOrderId(request.getOrderId());
                if (woc != null) {
                    return TryReserveOrderCouponResponseDTO.builder()
                            .orderId(request.getOrderId()).userCouponId(woc.getUserCouponId())
                            .discountAmount(woc.getDiscountAmountSnapshot()).status(woc.getStatus()).build();
                }
            }
            throw new AppException(ResponseCode.COUPON_RESERVATION_CONFLICT.getCode(),
                    "券已被其他订单预留 userCouponId=" + request.getUserCouponId());
        }

        OrderCoupon oc = new OrderCoupon();
        oc.reserveAsNew(request.getOrderId(), request.getUserCouponId(), request.getUserId(),
                request.getSpuId(), request.getExpectedDiscountAmount(), fingerprint);
        orderCouponRepository.save(oc);

        return TryReserveOrderCouponResponseDTO.builder()
                .orderId(request.getOrderId()).userCouponId(oc.getUserCouponId())
                .discountAmount(oc.getDiscountAmountSnapshot()).status(oc.getStatus()).build();
    }

    /** 对账只读查询（读取 Order 决策用） */
    public CouponReservationDTO queryOrderCouponReservation(Long orderId) {
        OrderCoupon oc = orderCouponRepository.findByOrderId(orderId);
        if (oc == null) {
            return null;
        }
        return CouponReservationDTO.builder()
                .requestId(null).userCouponId(oc.getUserCouponId()).orderId(oc.getOrderId())
                .spuId(oc.getSpuId()).discountAmount(oc.getDiscountAmountSnapshot()).status(oc.getStatus())
                .build();
    }

    /** 创建 Confirm：OrderCoupon RESERVED→ORDER_CONFIRMED + UserCoupon RESERVING→LOCKED */
    @Transactional
    public void confirmOrderCreation(Long orderId) {
        OrderCoupon oc = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (oc == null) {
            throw new AppException(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "无订单券参与记录，创建决策协议错误 orderId=" + orderId);
        }
        if (!oc.markCreationConfirmed()) {
            return; // 幂等或后继 no-op
        }
        UserCoupon uc = requireOwnedCouponForUpdate(oc, orderId);
        if (!uc.isReserving()) {
            throw couponStateConflict(orderId, "创建 Confirm 要求 UserCoupon=RESERVING，实际=" + uc.getStatus());
        }
        int couponUpdated = userCouponRepository.confirmReservationCas(
                uc.getUserCouponId(), orderId, uc.getVersion());
        if (couponUpdated != 1) {
            throw couponStateConflict(orderId, "创建 Confirm 的 UserCoupon CAS 失败");
        }
        int updated = orderCouponRepository.updateStatusCasVersion(oc.getId(),
                Constants.OrderCouponStatus.RESERVED,
                Constants.OrderCouponStatus.ORDER_CONFIRMED,
                oc.getVersion());
        if (updated != 1) {
            throw new AppException(ResponseCode.ORDER_COUPON_STATUS_INVALID.getCode(),
                    "创建 Confirm CAS 失败 orderId=" + orderId);
        }
    }

    /** 创建 Cancel：无记录插墓碑；RESERVED 释放券 + CAS 到 CREATION_CANCELLED */
    @Transactional
    public void cancelOrderCreation(Long orderId) {
        OrderCoupon oc = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (oc == null) {
            OrderCoupon tombstone = new OrderCoupon();
            tombstone.reserveAsNew(orderId, null, null, null, null, null);
            tombstone.markCreationCancelled("ORDER_CREATION_ABORTED");
            try {
                orderCouponRepository.save(tombstone);
            } catch (DuplicateKeyException duplicate) {
                OrderCoupon winner = orderCouponRepository.findByOrderIdForUpdate(orderId);
                if (winner != null && !winner.isCreationCancelled()) {
                    throw new AppException(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                            "创建 Cancel 遇到并发非墓碑状态 orderId=" + orderId);
                }
            }
            return;
        }
        if (oc.isCreationCancelled()) {
            return; // 幂等
        }
        if (oc.isOrderConfirmed() || oc.isUsed() || oc.isReleased() || oc.isRestored()) {
            throw new AppException(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "券已确认/使用/释放/恢复，不能按创建失败释放 orderId=" + orderId);
        }
        if (!oc.markCreationCancelled("ORDER_CREATION_ABORTED")) {
            return;
        }
        if (oc.getUserCouponId() != null) {
            UserCoupon uc = requireOwnedCouponForUpdate(oc, orderId);
            String targetStatus = availableOrExpired(uc);
            int couponUpdated = userCouponRepository.releaseReservationCas(
                    uc.getUserCouponId(), orderId, targetStatus, uc.getVersion());
            if (couponUpdated != 1) {
                throw couponStateConflict(orderId, "创建 Cancel 的 UserCoupon CAS 失败");
            }
        }
        int updated = orderCouponRepository.updateStatusCasVersion(oc.getId(),
                Constants.OrderCouponStatus.RESERVED,
                Constants.OrderCouponStatus.CREATION_CANCELLED,
                oc.getVersion());
        if (updated != 1) {
            throw new AppException(ResponseCode.ORDER_COUPON_STATUS_INVALID.getCode(),
                    "创建 Cancel CAS 失败 orderId=" + orderId);
        }
    }

    /** UseCoupon（按 orderId）：OrderCoupon RESERVED/ORDER_CONFIRMED→USED + UserCoupon LOCKED/RESERVING→USED */
    @Transactional
    public void useOrderCoupon(Long orderId, Long usedAt) {
        OrderCoupon oc = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (oc == null || oc.getUserCouponId() == null) {
            return; // 无券订单
        }
        String fromStatus = oc.getStatus();
        if (!oc.markUsed()) {
            return; // 幂等
        }
        UserCoupon uc = requireOwnedCouponForUpdate(oc, orderId);
        int couponUpdated = userCouponRepository.useByOrderIdCas(
                uc.getUserCouponId(), orderId, uc.getVersion());
        if (couponUpdated != 1) {
            throw couponStateConflict(orderId, "核销 UserCoupon CAS 失败");
        }
        int branchUpdated = orderCouponRepository.updateStatusCasVersion(oc.getId(), fromStatus,
                Constants.OrderCouponStatus.USED, oc.getVersion());
        if (branchUpdated != 1) {
            throw couponStateConflict(orderId, "核销 OrderCoupon CAS 失败");
        }
    }

    /** ReleaseCoupon（按 orderId）：OrderCoupon RESERVED/ORDER_CONFIRMED→RELEASED + UserCoupon 恢复 */
    @Transactional
    public void releaseOrderCoupon(Long orderId, String reason) {
        OrderCoupon oc = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (oc == null || oc.getUserCouponId() == null) {
            return;
        }
        String fromStatus = oc.getStatus();
        if (!oc.release(reason)) {
            return;
        }
        UserCoupon uc = requireOwnedCouponForUpdate(oc, orderId);
        String targetStatus = availableOrExpired(uc);
        int couponUpdated = userCouponRepository.releaseReservationCas(
                uc.getUserCouponId(), orderId, targetStatus, uc.getVersion());
        if (couponUpdated != 1) {
            throw couponStateConflict(orderId, "释放 UserCoupon CAS 失败");
        }
        int branchUpdated = orderCouponRepository.updateStatusCasVersion(oc.getId(), fromStatus,
                Constants.OrderCouponStatus.RELEASED, oc.getVersion());
        if (branchUpdated != 1) {
            throw couponStateConflict(orderId, "释放 OrderCoupon CAS 失败");
        }
    }

    /** RestoreCoupon（按 orderId）：OrderCoupon USED/RESERVED/ORDER_CONFIRMED→RESTORED + UserCoupon 恢复/补发 */
    @Transactional
    public void restoreOrderCoupon(String refundId, Long orderId, String reason) {
        OrderCoupon oc = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (oc == null || oc.getUserCouponId() == null) {
            return;
        }
        String fromStatus = oc.getStatus();
        if (!oc.restore(refundId)) {
            return;
        }
        UserCoupon uc = requireOwnedCouponForUpdate(oc, orderId);
        String targetStatus = availableOrExpired(uc);
        int couponUpdated = userCouponRepository.restoreByRefundCas(
                uc.getUserCouponId(), orderId, refundId, targetStatus, uc.getVersion());
        if (couponUpdated != 1) {
            throw couponStateConflict(orderId, "退款恢复 UserCoupon CAS 失败");
        }
        int branchUpdated = orderCouponRepository.updateStatusCasVersion(oc.getId(), fromStatus,
                Constants.OrderCouponStatus.RESTORED, oc.getVersion());
        if (branchUpdated != 1) {
            throw couponStateConflict(orderId, "退款恢复 OrderCoupon CAS 失败");
        }
    }

    @Transactional
    public void handleUseCoupon(UseCouponCommand command) {
        useOrderCoupon(command.getOrderId(), command.getUsedAt());
    }

    @Transactional
    public void handleReleaseCoupon(ReleaseCouponCommand command) {
        releaseOrderCoupon(command.getOrderId(), command.getReason());
    }

    @Transactional
    public void handleRestoreCoupon(RestoreCouponCommand command) {
        restoreOrderCoupon(command.getRefundId(), command.getOrderId(), command.getReason());
    }

    private String couponFingerprint(Long userId, Long userCouponId, Long spuId,
                                     Long baseAmount, Long expectedDiscountAmount) {
        String canonical = "v1|userId=" + userId + "|userCouponId=" + userCouponId
                + "|spuId=" + spuId + "|baseAmount=" + baseAmount
                + "|expectedDiscountAmount=" + expectedDiscountAmount;
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(canonical.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                result.append(String.format("%02x", value));
            }
            return result.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private UserCoupon requireOwnedCouponForUpdate(OrderCoupon orderCoupon, Long orderId) {
        UserCoupon coupon = userCouponRepository.findByIdForUpdate(orderCoupon.getUserCouponId());
        if (coupon == null || !Objects.equals(coupon.getReservationOrderId(), orderId)) {
            throw couponStateConflict(orderId, "UserCoupon 不存在或不属于该订单");
        }
        return coupon;
    }

    private String availableOrExpired(UserCoupon coupon) {
        return coupon.isEffective() ? Constants.CouponStatus.AVAILABLE : Constants.CouponStatus.EXPIRED;
    }

    private AppException couponStateConflict(Long orderId, String detail) {
        return new AppException(ResponseCode.COUPON_RESERVATION_CONFLICT.getCode(),
                detail + " orderId=" + orderId);
    }

    private CouponPriceResultDTO toPriceResultDTO(CouponPriceResult r) {
        return CouponPriceResultDTO.builder()
                .spuId(r.getSpuId()).couponAvailable(r.getCouponAvailable())
                .userCouponId(r.getUserCouponId()).discountAmount(r.getDiscountAmount())
                .normalCouponPrice(r.getNormalCouponPrice()).groupCouponPrice(r.getGroupCouponPrice())
                .build();
    }
}
