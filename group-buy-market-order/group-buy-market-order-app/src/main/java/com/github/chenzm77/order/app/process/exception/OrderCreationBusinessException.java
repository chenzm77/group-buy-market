package com.github.chenzm77.order.app.process.exception;

import com.github.chenzm77.order.types.exception.AppException;

/**
 * 创建参与者已经给出确定业务拒绝；Order 可以安全地把 Process 决定为 ABORTED。
 * 技术异常和无法识别的远端异常不得伪装成本异常。
 */
public class OrderCreationBusinessException extends AppException {

    private static final long serialVersionUID = 1L;

    public OrderCreationBusinessException(String code, String message) {
        super(code, message);
    }
}
