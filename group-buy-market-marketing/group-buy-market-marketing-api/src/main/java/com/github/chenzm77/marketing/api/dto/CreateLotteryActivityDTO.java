package com.github.chenzm77.marketing.api.dto;

import java.io.Serializable;
import java.util.List;
import lombok.Data;

@Data
public class CreateLotteryActivityDTO implements Serializable {
    private String name;
    /** Unix 秒，包含起止两端。 */
    private Long startTime;
    private Long endTime;
    private Integer dailyDrawLimit;
    private Integer totalDrawLimit;
    private List<Prize> prizes;

    @Data
    public static class Prize implements Serializable {
        private String label;
        private String prizeType;
        private Long templateId;
        private Integer weight;
        private Long stock;
    }
}
