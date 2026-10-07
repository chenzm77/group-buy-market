package com.github.chenzm77.groupbuy.trigger.job;

import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/**
 * 团超时 DB 扫描兜底：配合 CloseExpiredTeam 延时命令，防止延时消息丢失/延迟导致团未关闭。
 * FORMING 团按 team expireTime 关闭；PENDING_ORDER 幽灵占位由阶段 1 的短超时扫描处理。
 */
@Slf4j
@Component
public class TeamTimeoutScanJob {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Scheduled(fixedDelay = 60_000)
    public void scanExpiredTeams() {
        try {
            groupBuyApplicationService.scanExpiredTeams();
        } catch (Exception e) {
            log.error("TeamTimeoutScanJob scan expired teams failed", e);
        }
    }
}
