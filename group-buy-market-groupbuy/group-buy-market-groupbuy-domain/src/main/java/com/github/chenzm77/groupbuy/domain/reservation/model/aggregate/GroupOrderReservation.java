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
