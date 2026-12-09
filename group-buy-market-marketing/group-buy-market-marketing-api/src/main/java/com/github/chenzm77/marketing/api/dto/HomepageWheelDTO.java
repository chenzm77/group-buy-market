package com.github.chenzm77.marketing.api.dto;

import java.io.Serializable;
import java.util.List;
import lombok.Data;

@Data
public class HomepageWheelDTO implements Serializable {
    private Long lotteryActivityId;
    private String name;
    private Long startTime;
    private Long endTime;
    private Integer dailyDrawLimit;
    private Integer totalDrawLimit;
    private List<Prize> prizes;

    @Data
    public static class Prize implements Serializable {
        private Long prizeId;
        private String label;
        private String prizeType;
    }
}
