package com.github.chenzm77.order.api.dto;

import lombok.Data;

import java.io.Serializable;

@Data
public class ListOrdersRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** ALL / CREATED / WAIT_GROUP / WAIT_SHIP / WAIT_RECEIVE / RECEIVED / AFTER_SALES / CLOSED / CANCELLED */
    private String filter;
    /** 翻页时一起传上页最后一单的 createTime（秒）与 orderId。 */
    private Long beforeCreateTime;
    private Long beforeOrderId;
    private Integer limit;
}
