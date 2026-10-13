package com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate;

import com.github.chenzm77.fulfillment.types.common.Constants;
import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.*;

import java.io.Serializable;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FulfillmentOrder implements Serializable {
    private Long id;
    private Long orderId;
    private Long userId;
    private String addressSnapshot;
    private String status;
    private String logisticsCompany;
    private String logisticsNo;
    private Long shipTime;
    private Long receiveTime;
    private Long createTime;
    private Long updateTime;

    public static FulfillmentOrder create(Long orderId, Long userId, String addressSnapshot) {
        long now = Instant.now().getEpochSecond();
        return FulfillmentOrder.builder().orderId(orderId).userId(userId).addressSnapshot(addressSnapshot)
                .status(Constants.FulfillmentStatus.WAIT_SHIP).createTime(now).updateTime(now).build();
    }

    public void ship(String logisticsCompany, String logisticsNo) {
        mustBe(Constants.FulfillmentStatus.WAIT_SHIP);
        this.logisticsCompany = logisticsCompany;
        this.logisticsNo = logisticsNo;
        this.shipTime = Instant.now().getEpochSecond();
        this.status = Constants.FulfillmentStatus.SHIPPED;
        touch();
    }

    /** 管理员确认到货：SHIPPED → ARRIVED */
    public void arrive() {
        mustBe(Constants.FulfillmentStatus.SHIPPED);
        this.status = Constants.FulfillmentStatus.ARRIVED;
        touch();
    }

    /** 用户确认收货：ARRIVED → RECEIVED */
    public void receive() {
        mustBe(Constants.FulfillmentStatus.ARRIVED);
        this.receiveTime = Instant.now().getEpochSecond();
        this.status = Constants.FulfillmentStatus.RECEIVED;
        touch();
    }

    public void refund() {
        if (Constants.FulfillmentStatus.REFUNDED.equals(this.status)) {
            return;
        }
        this.status = Constants.FulfillmentStatus.REFUNDED;
        touch();
    }

    private void mustBe(String expected) {
        if (!expected.equals(this.status)) {
            throw new AppException(
                    ResponseCode.FULFILLMENT_STATUS_INVALID.getCode(),
                    "履约状态不允许",
                    ResponseCode.FULFILLMENT_STATUS_INVALID.getCategory());
        }
    }

    private void touch() {
        this.updateTime = Instant.now().getEpochSecond();
    }
}
