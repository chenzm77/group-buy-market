package com.github.chenzm77.order.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 创建决策只读查询（供三参与者对账）。
 * 不携带终端用户上下文，不改变租约。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCreationDecisionDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 是否找到该 orderId 的创建流程 */
    private Boolean found;
    private Long orderId;
    /** TRYING / COMMITTED / ABORTED */
    private String status;
    private Long leaseUntil;
    private Long decisionDeadline;
    private Long updateTime;
}
