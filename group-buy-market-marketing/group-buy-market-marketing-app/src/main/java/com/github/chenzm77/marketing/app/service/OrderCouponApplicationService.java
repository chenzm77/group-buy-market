package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.api.dto.CouponReservationDTO;
import com.github.chenzm77.marketing.api.dto.TryReserveOrderCouponRequestDTO;
import com.github.chenzm77.marketing.api.dto.TryReserveOrderCouponResponseDTO;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderCouponApplicationService {
    private final UserCouponRepository userCouponRepository;
    private final OrderCouponRepository orderCouponRepository;

    @Transactional
    public TryReserveOrderCouponResponseDTO tryReserveOrderCoupon(TryReserveOrderCouponRequestDTO request) {
        if (request == null || request.getOrderId() == null || request.getUserCouponId() == null) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "orderId/userCouponId 必填",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        Long orderId = request.getOrderId();
        String fingerprint = OrderCoupon.fingerprint(request.getUserId(), request.getUserCouponId(),
                request.getSpuId(), request.getBaseAmount(), request.getExpectedDiscountAmount());
        OrderCoupon reservation = new OrderCoupon();
        reservation.reserveAsNew(orderId, request.getUserCouponId(), request.getUserId(), request.getSpuId(),
                request.getExpectedDiscountAmount(), fingerprint);

        // Try 和 Cancel 都先锁订单分支，再锁用户券。整笔事务回滚时，新建的分支也会撤销。
        OrderCoupon branch = orderCouponRepository.createOrLock(reservation);
        branch.assertSameReservation(fingerprint);
        if (branch.isReserved()) {
            reserveUserCoupon(branch, request);
        }
        return TryReserveOrderCouponResponseDTO.builder().orderId(orderId).userCouponId(branch.getUserCouponId())
                .discountAmount(branch.getDiscountAmountSnapshot()).status(branch.getStatus()).build();
    }

    private void reserveUserCoupon(OrderCoupon branch, TryReserveOrderCouponRequestDTO request) {
        Long orderId = branch.getOrderId();
        UserCoupon coupon = userCouponRepository.findByIdForUpdate(branch.getUserCouponId());
        if (coupon == null) {
            throw new AppException(ResponseCode.COUPON_NOT_FOUND.getCode(), "券不存在",
                    ResponseCode.COUPON_NOT_FOUND.getCategory());
        }
        // 同一订单重试时使用原报价，即使券在两次请求之间已过有效期。
        if (coupon.isReserving() && Objects.equals(coupon.getReservationOrderId(), orderId)) {
            return;
        }
        coupon.assertReservable(request.getUserId(), request.getSpuId(), request.getBaseAmount(),
                request.getExpectedDiscountAmount());
        if (userCouponRepository.reserveByOrderIdCas(coupon.getUserCouponId(), orderId, coupon.getVersion()) != 1) {
            throw couponStateConflict(orderId, "预留用户券失败");
        }
    }

    public CouponReservationDTO queryOrderCouponReservation(Long orderId) {
        OrderCoupon branch = orderCouponRepository.findByOrderId(orderId);
        if (branch == null) return null;
        return CouponReservationDTO.builder().requestId(null).userCouponId(branch.getUserCouponId())
                .orderId(branch.getOrderId()).spuId(branch.getSpuId())
                .discountAmount(branch.getDiscountAmountSnapshot()).status(branch.getStatus()).build();
    }

    @Transactional
    public void confirmOrderCreation(Long orderId) {
        OrderCoupon branch = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (branch == null) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "无订单券参与记录，创建决策协议错误 orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        if (!branch.markCreationConfirmed()) {
            log.debug("event=marketing.coupon.confirm.ignored orderId={}", orderId);
            return;
        }
        UserCoupon coupon = requireOwnedCouponForUpdate(branch, orderId);
        if (!coupon.isReserving()) {
            throw couponStateConflict(orderId, "创建 Confirm 要求 UserCoupon=RESERVING，实际=" + coupon.getStatus());
        }
        if (userCouponRepository.confirmReservationCas(
                coupon.getUserCouponId(), orderId, coupon.getVersion()) != 1) {
            throw couponStateConflict(orderId, "创建 Confirm 的 UserCoupon CAS 失败");
        }
        if (orderCouponRepository.updateStatus(branch, Constants.OrderCouponStatus.RESERVED) != 1) {
            throw new AppException(
                    ResponseCode.ORDER_COUPON_STATUS_INVALID.getCode(),
                    "创建 Confirm CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_COUPON_STATUS_INVALID.getCategory());
        }
        log.info("event=marketing.coupon.confirm.staged orderId={}", orderId);
    }

    @Transactional
    public void cancelOrderCreation(Long orderId) {
        OrderCoupon branch = orderCouponRepository.createOrLock(OrderCoupon.cancellationTombstone(orderId));
        if (branch.isCreationCancelled()) {
            log.debug("event=marketing.coupon.cancel.ignored orderId={}", orderId);
            return;
        }
        if (branch.isOrderConfirmed() || branch.isUsed() || branch.isReleased() || branch.isRestored()) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "券已确认/使用/释放/恢复，不能按创建失败释放 orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        if (!branch.markCreationCancelled("ORDER_CREATION_ABORTED")) {
            return;
        }
        if (branch.getUserCouponId() != null) {
            UserCoupon coupon = requireOwnedCouponForUpdate(branch, orderId);
            if (userCouponRepository.releaseReservationCas(coupon.getUserCouponId(), orderId,
                    availableOrExpired(coupon), coupon.getVersion()) != 1) {
                throw couponStateConflict(orderId, "创建 Cancel 的 UserCoupon CAS 失败");
            }
        }
        if (orderCouponRepository.updateStatus(branch, Constants.OrderCouponStatus.RESERVED) != 1) {
            throw new AppException(
                    ResponseCode.ORDER_COUPON_STATUS_INVALID.getCode(),
                    "创建 Cancel CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_COUPON_STATUS_INVALID.getCategory());
        }
        log.info("event=marketing.coupon.cancel.staged orderId={}", orderId);
    }

    @Transactional
    public void useOrderCoupon(Long orderId) {
        OrderCoupon branch = requireOrderCouponForUpdate(orderId);
        String fromStatus = branch.getStatus();
        if (!branch.markUsed()) {
            return;
        }
        UserCoupon coupon = requireOwnedCouponForUpdate(branch, orderId);
        if (userCouponRepository.useByOrderIdCas(
                coupon.getUserCouponId(), orderId, coupon.getVersion()) != 1) {
            throw couponStateConflict(orderId, "核销 UserCoupon CAS 失败");
        }
        if (orderCouponRepository.updateStatus(branch, fromStatus) != 1) {
            throw couponStateConflict(orderId, "核销 OrderCoupon CAS 失败");
        }
        log.info("event=marketing.coupon.used.staged orderId={}", orderId);
    }

    @Transactional
    public void releaseOrderCoupon(Long orderId, String reason) {
        OrderCoupon branch = requireOrderCouponForUpdate(orderId);
        String fromStatus = branch.getStatus();
        if (!branch.release(reason)) {
            return;
        }
        UserCoupon coupon = requireOwnedCouponForUpdate(branch, orderId);
        if (userCouponRepository.releaseReservationCas(coupon.getUserCouponId(), orderId,
                availableOrExpired(coupon), coupon.getVersion()) != 1) {
            throw couponStateConflict(orderId, "释放 UserCoupon CAS 失败");
        }
        if (orderCouponRepository.updateStatus(branch, fromStatus) != 1) {
            throw couponStateConflict(orderId, "释放 OrderCoupon CAS 失败");
        }
        log.info("event=marketing.coupon.released.staged orderId={}", orderId);
    }

    @Transactional
    public void restoreOrderCoupon(String refundNo, Long orderId) {
        OrderCoupon branch = requireOrderCouponForUpdate(orderId);
        String fromStatus = branch.getStatus();
        if (!branch.restore(refundNo)) {
            return;
        }
        UserCoupon coupon = requireOwnedCouponForUpdate(branch, orderId);
        if (userCouponRepository.restoreByRefundCas(coupon.getUserCouponId(), orderId, refundNo,
                availableOrExpired(coupon), coupon.getVersion()) != 1) {
            throw couponStateConflict(orderId, "退款恢复 UserCoupon CAS 失败");
        }
        if (orderCouponRepository.updateStatus(branch, fromStatus) != 1) {
            throw couponStateConflict(orderId, "退款恢复 OrderCoupon CAS 失败");
        }
        log.info("event=marketing.coupon.restored.staged orderId={}", orderId);
    }

    private OrderCoupon requireOrderCouponForUpdate(Long orderId) {
        OrderCoupon branch = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (branch == null || branch.getUserCouponId() == null) {
            throw couponStateConflict(orderId, "有券订单缺少预留记录");
        }
        return branch;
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
        log.warn("event=marketing.coupon.state_conflict orderId={}", orderId);
        return new AppException(
                ResponseCode.COUPON_RESERVATION_CONFLICT.getCode(),
                detail + " orderId=" + orderId,
                ResponseCode.COUPON_RESERVATION_CONFLICT.getCategory());
    }
}
