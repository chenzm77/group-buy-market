package com.github.chenzm77.goods.domain.activity.model.entity;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActivityItem implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long activityId;
    private Long skuId;
    private Long seckillPrice;
    private Long createTime;

    public void changePrice(Long seckillPrice) {
        if (seckillPrice == null || seckillPrice <= 0) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "拼团价必须为正数",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        this.seckillPrice = seckillPrice;
    }
}
