package com.github.chenzm77.marketing.domain.service.impl;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import com.github.chenzm77.marketing.domain.service.MarketingDomainService;
import com.github.chenzm77.marketing.domain.service.model.CouponPriceResult;
import com.github.chenzm77.marketing.domain.service.model.OrderCouponReservationCommand;
import com.github.chenzm77.marketing.domain.service.model.OrderCouponReservationResult;
import com.github.chenzm77.marketing.domain.service.model.SpuPriceContext;
import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Slf4j
@Service
public class MarketingDomainServiceImpl implements MarketingDomainService {

    @Resource
    private UserCouponRepository userCouponRepository;

    @Resource
    private OrderCouponRepository orderCouponRepository;

    @Override
    public OrderCouponReservationResult tryReserveOrderCoupon(OrderCouponReservationCommand command) {
        if (command == null || command.getOrderId() == null || command.getUserCouponId() == null) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "orderId/userCouponId 必填",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        String fingerprint = couponFingerprint(command.getUserId(), command.getUserCouponId(),
                command.getSpuId(), command.getBaseAmount(), command.getExpectedDiscountAmount());

        OrderCoupon existing = orderCouponRepository.findByOrderIdForUpdate(command.getOrderId());
        if (existing != null) {
            if (existing.isCreationCancelled()) {
                log.warn("event=marketing.coupon.try.suspended orderId={}", command.getOrderId());
                throw new AppException(
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                        "订单创建已取消（墓碑），拒绝迟到券 Try orderId=" + command.getOrderId(),
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
            }
            if (!Objects.equals(existing.getResourceFingerprint(), fingerprint)) {
                throw new AppException(
                        ResponseCode.COUPON_RESERVATION_CONFLICT.getCode(),
                        "同一 orderId 不同券参数 orderId=" + command.getOrderId(),
                        ResponseCode.COUPON_RESERVATION_CONFLICT.getCategory());
            }
            if (existing.isReleased() || existing.isRestored()) {
                throw new AppException(
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                        "券分支已经释放/恢复，不能重新声明 Try 成功 orderId=" + command.getOrderId(),
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
            }
            log.debug("event=marketing.coupon.try.reused orderId={} status={}", command.getOrderId(), existing.getStatus());
            return toReservationResult(existing);
        }

        UserCoupon userCoupon = userCouponRepository.findByIdForUpdate(command.getUserCouponId());
        if (userCoupon == null || !Objects.equals(userCoupon.getUserId(), command.getUserId())
                || !Objects.equals(userCoupon.getSpuId(), command.getSpuId())) {
            throw new AppException(
                    ResponseCode.COUPON_NOT_FOUND.getCode(),
                    "券不存在/不匹配",
                    ResponseCode.COUPON_NOT_FOUND.getCategory());
        }
        if (!userCoupon.isAvailable()) {
            throw new AppException(
                    ResponseCode.COUPON_STATUS_INVALID.getCode(),
                    "券不可用",
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        if (!userCoupon.isEffective()) {
            throw new AppException(
                    ResponseCode.COUPON_EXPIRED.getCode(),
                    "券已过期",
                    ResponseCode.COUPON_EXPIRED.getCategory());
        }
        if (command.getBaseAmount() == null || command.getExpectedDiscountAmount() == null
                || command.getExpectedDiscountAmount() <= 0 || command.getExpectedDiscountAmount() >= command.getBaseAmount()
                || !Objects.equals(userCoupon.getDiscountAmountSnapshot(), command.getExpectedDiscountAmount())) {
            throw new AppException(
                    ResponseCode.COUPON_STATUS_INVALID.getCode(),
                    "券优惠与冻结报价不符",
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        int reserved = userCouponRepository.reserveByOrderIdCas(userCoupon.getUserCouponId(),
                command.getOrderId(), userCoupon.getVersion());
        if (reserved != 1) {
            UserCoupon winner = userCouponRepository.findByIdForUpdate(command.getUserCouponId());
            if (winner != null && Objects.equals(winner.getReservationOrderId(), command.getOrderId())) {
                OrderCoupon winningBranch = orderCouponRepository.findByOrderId(command.getOrderId());
                if (winningBranch != null) {
                    return toReservationResult(winningBranch);
                }
            }
            throw new AppException(
                    ResponseCode.COUPON_RESERVATION_CONFLICT.getCode(),
                    "券已被其他订单预留 userCouponId=" + command.getUserCouponId(),
                    ResponseCode.COUPON_RESERVATION_CONFLICT.getCategory());
        }

        OrderCoupon branch = new OrderCoupon();
        branch.reserveAsNew(command.getOrderId(), command.getUserCouponId(), command.getUserId(),
                command.getSpuId(), command.getExpectedDiscountAmount(), fingerprint);
        orderCouponRepository.save(branch);
        log.info("event=marketing.coupon.try.staged orderId={} userCouponId={}", command.getOrderId(), command.getUserCouponId());
        return toReservationResult(branch);
    }

    @Override
    public OrderCoupon queryOrderCouponReservation(Long orderId) {
        log.debug("event=marketing.coupon.reservation.query orderId={}", orderId);
        return orderCouponRepository.findByOrderId(orderId);
    }

    @Override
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

    @Override
    public void cancelOrderCreation(Long orderId) {
        OrderCoupon branch = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (branch == null) {
            OrderCoupon tombstone = new OrderCoupon();
            tombstone.reserveAsNew(orderId, null, null, null, null, null);
            tombstone.markCreationCancelled("ORDER_CREATION_ABORTED");
            if (!orderCouponRepository.saveIfAbsent(tombstone)) {
                OrderCoupon winner = orderCouponRepository.findByOrderIdForUpdate(orderId);
                if (winner != null && !winner.isCreationCancelled()) {
                    throw new AppException(
                            ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                            "创建 Cancel 遇到并发非墓碑状态 orderId=" + orderId,
                            ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
                }
            }
            return;
        }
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

    @Override
    public void useOrderCoupon(Long orderId, Long usedAt) {
        OrderCoupon branch = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (branch == null || branch.getUserCouponId() == null) {
            return;
        }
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

    @Override
    public void releaseOrderCoupon(Long orderId, String reason) {
        OrderCoupon branch = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (branch == null || branch.getUserCouponId() == null) {
            return;
        }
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

    @Override
    public void restoreOrderCoupon(String refundId, Long orderId, String reason) {
        OrderCoupon branch = orderCouponRepository.findByOrderIdForUpdate(orderId);
        if (branch == null || branch.getUserCouponId() == null) {
            return;
        }
        String fromStatus = branch.getStatus();
        if (!branch.restore(refundId)) {
            return;
        }
        UserCoupon coupon = requireOwnedCouponForUpdate(branch, orderId);
        if (userCouponRepository.restoreByRefundCas(coupon.getUserCouponId(), orderId, refundId,
                availableOrExpired(coupon), coupon.getVersion()) != 1) {
            throw couponStateConflict(orderId, "退款恢复 UserCoupon CAS 失败");
        }
        if (orderCouponRepository.updateStatus(branch, fromStatus) != 1) {
            throw couponStateConflict(orderId, "退款恢复 OrderCoupon CAS 失败");
        }
        log.info("event=marketing.coupon.restored.staged orderId={}", orderId);
    }

    @Override
    public Long previewCoupon(Long userId, Long userCouponId, Long spuId, Long baseAmount) {
        UserCoupon coupon = userCouponRepository.findById(userCouponId);
        if (coupon == null) {
            throw new AppException(
                    ResponseCode.COUPON_NOT_FOUND.getCode(),
                    ResponseCode.COUPON_NOT_FOUND.getInfo(),
                    ResponseCode.COUPON_NOT_FOUND.getCategory());
        }
        if (!userId.equals(coupon.getUserId())) {
            throw new AppException(
                    ResponseCode.COUPON_STATUS_INVALID.getCode(),
                    ResponseCode.COUPON_STATUS_INVALID.getInfo(),
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        if (!spuId.equals(coupon.getSpuId())) {
            throw new AppException(
                    ResponseCode.COUPON_NOT_MATCH_SPU.getCode(),
                    ResponseCode.COUPON_NOT_MATCH_SPU.getInfo(),
                    ResponseCode.COUPON_NOT_MATCH_SPU.getCategory());
        }
        if (!coupon.isEffective()) {
            throw new AppException(
                    ResponseCode.COUPON_EXPIRED.getCode(),
                    ResponseCode.COUPON_EXPIRED.getInfo(),
                    ResponseCode.COUPON_EXPIRED.getCategory());
        }
        // 券已被其他订单预留/锁定：明确不可用，禁止静默按原价下单
        if (!coupon.isAvailable()) {
            throw new AppException(
                    ResponseCode.COUPON_STATUS_INVALID.getCode(),
                    ResponseCode.COUPON_STATUS_INVALID.getInfo(),
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        long discount = coupon.getDiscountAmountSnapshot() == null ? 0L : coupon.getDiscountAmountSnapshot();
        if (baseAmount == null || discount <= 0 || discount >= baseAmount) {
            throw new AppException(
                    ResponseCode.COUPON_STATUS_INVALID.getCode(),
                    "用券后实付金额必须大于零",
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        log.debug("event=marketing.coupon.preview.completed userId={} userCouponId={} spuId={}", userId, userCouponId, spuId);
        return discount;
    }

    @Override
    public List<UserCoupon> findAvailableCoupons(Long userId, Long spuId) {
        log.debug("event=marketing.coupon.available.query userId={} spuId={}", userId, spuId);
        return userCouponRepository.findAvailableByUserAndSpu(userId, spuId);
    }

    @Override
    public List<CouponPriceResult> batchQueryBestCouponPrice(Long userId, List<SpuPriceContext> contexts) {
        List<CouponPriceResult> results = new ArrayList<>();
        if (userId == null || contexts == null || contexts.isEmpty()) {
            return results;
        }
        List<Long> spuIds = contexts.stream().map(SpuPriceContext::getSpuId).distinct().toList();
        var couponsBySpu = userCouponRepository.findAvailableForSpus(userId, spuIds).stream()
                .collect(Collectors.groupingBy(UserCoupon::getSpuId));
        for (SpuPriceContext ctx : contexts) {
            Long displayedPrice = ctx.getGroupMinPrice() != null ? ctx.getGroupMinPrice() : ctx.getNormalMinPrice();
            UserCoupon best = couponsBySpu.getOrDefault(ctx.getSpuId(), List.of()).stream()
                    .filter(c -> displayedPrice != null && c.getDiscountAmountSnapshot() > 0
                            && c.getDiscountAmountSnapshot() < displayedPrice)
                    .max(Comparator.comparing(UserCoupon::getDiscountAmountSnapshot))
                    .orElse(null);
            if (best == null) {
                results.add(CouponPriceResult.builder()
                        .spuId(ctx.getSpuId()).couponAvailable(false).build());
                continue;
            }
            long discount = best.getDiscountAmountSnapshot();
            Long normalCouponPrice = ctx.getNormalMinPrice() == null || ctx.getNormalMinPrice() <= discount
                    ? null : ctx.getNormalMinPrice() - discount;
            Long groupCouponPrice = ctx.getGroupMinPrice() == null || ctx.getGroupMinPrice() <= discount
                    ? null : ctx.getGroupMinPrice() - discount;
            results.add(CouponPriceResult.builder()
                    .spuId(ctx.getSpuId()).couponAvailable(true)
                    .userCouponId(best.getUserCouponId()).discountAmount(discount)
                    .normalCouponPrice(normalCouponPrice).groupCouponPrice(groupCouponPrice)
                    .build());
        }
        log.debug("event=marketing.coupon.batch_price.completed userId={} resultCount={}", userId, results.size());
        return results;
    }

    private OrderCouponReservationResult toReservationResult(OrderCoupon branch) {
        return OrderCouponReservationResult.builder()
                .orderId(branch.getOrderId())
                .userCouponId(branch.getUserCouponId())
                .discountAmount(branch.getDiscountAmountSnapshot())
                .status(branch.getStatus())
                .build();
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
        log.warn("event=marketing.coupon.state_conflict orderId={}", orderId);
        return new AppException(
                ResponseCode.COUPON_RESERVATION_CONFLICT.getCode(),
                detail + " orderId=" + orderId,
                ResponseCode.COUPON_RESERVATION_CONFLICT.getCategory());
    }
}
