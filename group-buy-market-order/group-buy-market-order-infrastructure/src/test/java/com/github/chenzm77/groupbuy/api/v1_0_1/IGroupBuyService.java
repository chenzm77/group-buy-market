package com.github.chenzm77.groupbuy.api.v1_0_1;

/** 双版本联调的测试契约。第二版改用标量入参，用来验证两个适配器可独立编译。 */
public interface IGroupBuyService {
    String VERSION = "1.0.1";
    String tryReserveGroupSeat(long orderId);
}
