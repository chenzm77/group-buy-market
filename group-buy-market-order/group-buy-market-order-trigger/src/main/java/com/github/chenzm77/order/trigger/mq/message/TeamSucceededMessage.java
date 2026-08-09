package com.github.chenzm77.order.trigger.mq.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/** 成团事实（消费 groupbuy.event.topic:TeamSucceeded 的本地模型，Schema 归 groupbuy） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TeamSucceededMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long activityId;
    private Long skuId;
    private Integer teamSize;
    private List<Long> orderIds;
}
