package com.github.chenzm77.inventory.app.service;

/** 库存对账上次扫描到的位置，同一秒内按订单 ID 接续。 */
public record ReservationScanCursor(long createTime, long orderId) {
}
