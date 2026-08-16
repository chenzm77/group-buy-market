package com.github.chenzm77.order.app.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 未支付超时关单命令（发送 order.command.topic:CancelUnpaidOrder 的本地模型；延时是投递属性） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CancelUnpaidOrderMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private String expectedStatus;
    private Long deadlineAt;
}
