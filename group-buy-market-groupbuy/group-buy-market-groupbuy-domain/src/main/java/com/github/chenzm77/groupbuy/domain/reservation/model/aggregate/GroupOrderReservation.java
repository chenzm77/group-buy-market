package com.github.chenzm77.groupbuy.domain.reservation.model.aggregate;

import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * v2.1 TCC：订单级拼团预留分支（一个 orderId → 一个 Reservation → 一个 TeamMember → 一个团位）。
 * 状态：TRIED/CONFIRMED/CANCELLED。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupOrderReservation implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long spuId;
    private Long activityId;
    private Long userId;
    private String groupAction;
    private Long targetTeamId;
    private Integer targetCount;
    private Long expireSeconds;
    private Long teamId;
    private Long teamMemberId;
    private String resourceFingerprint;
    private String status;
    private String cancelReason;
    private Long version;
    private Long createTime;
    private Long updateTime;

    public static String fingerprint(Long userId, Long spuId, Long activityId, String groupAction,
                                     Long targetTeamId, Integer targetCount, Long expireSeconds) {
        String canonical = "v1|userId=" + userId + "|spuId=" + spuId
                + "|activityId=" + activityId + "|groupAction=" + groupAction
                + "|targetTeamId=" + targetTeamId + "|targetCount=" + targetCount
                + "|expireSeconds=" + expireSeconds;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }

    public static GroupOrderReservation cancelled(Long orderId) {
        GroupOrderReservation reservation = new GroupOrderReservation();
        reservation.reserveAsNew(orderId, null, null, null, null, null, null, null, null);
        reservation.markCancelled("ORDER_CREATION_ABORTED");
        return reservation;
    }

    public void assertSameTry(String fingerprint) {
        if (isCancelled()) {
            throw new AppException(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "已取消的拼团预留不接受 Try orderId=" + orderId, ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        if (!Objects.equals(resourceFingerprint, fingerprint)) {
            throw new AppException(ResponseCode.GROUP_RESERVATION_CONFLICT.getCode(),
                    "同一订单的拼团参数发生变化 orderId=" + orderId, ResponseCode.GROUP_RESERVATION_CONFLICT.getCategory());
        }
    }

    /** 首次 Try：TRIED */
    public void reserveAsNew(Long orderId, Long spuId, Long activityId, Long userId,
                             String groupAction, Long targetTeamId, Integer targetCount,
                             Long expireSeconds, String fingerprint) {
        long now = now();
        this.orderId = orderId;
        this.spuId = spuId;
        this.activityId = activityId;
        this.userId = userId;
        this.groupAction = groupAction;
        this.targetTeamId = targetTeamId;
        this.targetCount = targetCount;
        this.expireSeconds = expireSeconds;
        this.resourceFingerprint = fingerprint;
        this.status = Constants.ReservationStatus.TRIED;
        this.version = 0L;
        this.createTime = now;
        this.updateTime = now;
    }

    public boolean markConfirmed() {
        if (isConfirmed()) {
            return false; // 幂等
        }
        if (!isTried()) {
            throw invalidStatus("只有 TRIED 可确认");
        }
        this.status = Constants.ReservationStatus.CONFIRMED;
        touch();
        return true;
    }

    /** 首次 Try 在本地事务内创建完团和成员后绑定资源标识。 */
    public void attachResources(Long teamId, Long teamMemberId) {
        if (!isTried() || this.teamId != null || this.teamMemberId != null
                || teamId == null || teamMemberId == null) {
            throw invalidStatus("只有尚未绑定资源的 TRIED 分支可以回填 team/member");
        }
        this.teamId = teamId;
        this.teamMemberId = teamMemberId;
        this.version = this.version + 1;
        touch();
    }

    public boolean markCancelled(String reason) {
        if (isCancelled()) {
            return false; // 幂等
        }
        if (!isTried()) {
            throw invalidStatus("只有 TRIED 可取消");
        }
        this.status = Constants.ReservationStatus.CANCELLED;
        this.cancelReason = reason;
        touch();
        return true;
    }

    public boolean isTried() {
        return Constants.ReservationStatus.TRIED.equals(status);
    }

    public boolean isConfirmed() {
        return Constants.ReservationStatus.CONFIRMED.equals(status);
    }

    public boolean isCancelled() {
        return Constants.ReservationStatus.CANCELLED.equals(status);
    }

    private AppException invalidStatus(String message) {
        return new AppException(
                ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                message + "，当前状态=" + this.status,
                ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
    }

    private long now() {
        return Instant.now().getEpochSecond();
    }

    private void touch() {
        this.updateTime = now();
    }
}
