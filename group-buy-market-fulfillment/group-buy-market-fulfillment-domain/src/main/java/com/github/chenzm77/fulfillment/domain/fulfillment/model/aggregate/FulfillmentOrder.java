package com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate;

import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.*;

import java.io.Serializable;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.valueobject.ShippingAddress;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.valueobject.FulfillmentItem;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.valueobject.LogisticsInfo;
import static com.github.chenzm77.fulfillment.types.common.Constants.FulfillmentStatus.*;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FulfillmentOrder implements Serializable {
    private Long id;
    private Long orderId;
    private Long userId;
    private ShippingAddress addressSnapshot;
    private List<FulfillmentItem> items;
    private String status;
    private String logisticsCompany;
    private String logisticsNo;
    private Long shipTime;
    private Long receiveTime;
    private Long createTime;
    private Long updateTime;

    public static FulfillmentOrder create(Long orderId, Long userId, ShippingAddress addressSnapshot, List<FulfillmentItem> items) {
        long now = Instant.now().getEpochSecond();
        return FulfillmentOrder.builder().orderId(orderId).userId(userId).addressSnapshot(addressSnapshot)
                .items(items).status(WAIT_SHIP).createTime(now).updateTime(now).build();
    }

    public static FulfillmentOrder canceled(Long orderId, Long userId) {
        FulfillmentOrder order = create(orderId, userId, null, null);
        order.cancel();
        return order;
    }

    public boolean ship(LogisticsInfo logistics) {
        if ((SHIPPED.equals(status) || ARRIVED.equals(status) || RECEIVED.equals(status))
                && Objects.equals(logisticsCompany, logistics.company())
                && Objects.equals(logisticsNo, logistics.trackingNumber())) return false;
        mustBe(WAIT_SHIP);
        this.logisticsCompany = logistics.company();
        this.logisticsNo = logistics.trackingNumber();
        this.shipTime = Instant.now().getEpochSecond();
        this.status = SHIPPED;
        touch();
        return true;
    }

    /** 管理员确认到货：SHIPPED → ARRIVED */
    public boolean arrive() {
        if (ARRIVED.equals(status) || RECEIVED.equals(status)) return false;
        mustBe(SHIPPED);
        this.status = ARRIVED;
        touch();
        return true;
    }

    /** 用户确认收货：ARRIVED → RECEIVED */
    public boolean receive() {
        if (RECEIVED.equals(status)) return false;
        mustBe(ARRIVED);
        this.receiveTime = Instant.now().getEpochSecond();
        this.status = RECEIVED;
        touch();
        return true;
    }

    public boolean cancel() {
        if (!WAIT_SHIP.equals(status))
            return false;
        this.status = CANCELED;
        touch();
        return true;
    }

    public void assertOwner(Long currentUserId) {
        if (currentUserId == null || !currentUserId.equals(userId)) {
            var code = ResponseCode.FULFILLMENT_NOT_FOUND;
            throw new AppException(code.getCode(), code.getInfo(), code.getCategory());
        }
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
