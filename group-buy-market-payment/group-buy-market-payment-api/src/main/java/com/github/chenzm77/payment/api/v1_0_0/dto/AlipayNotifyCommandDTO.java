package com.github.chenzm77.payment.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AlipayNotifyCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 支付宝异步回调原始参数，由业务网关从 HTTP 转换后传入 */
    private Map<String, String> params;
}
