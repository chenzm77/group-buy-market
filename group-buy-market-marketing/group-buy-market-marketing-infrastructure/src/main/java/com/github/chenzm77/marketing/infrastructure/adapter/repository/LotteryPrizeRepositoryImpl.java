package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryPrize;
import com.github.chenzm77.marketing.domain.lottery.repository.LotteryPrizeRepository;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.LotteryPrizePO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class LotteryPrizeRepositoryImpl implements LotteryPrizeRepository {

    @Resource
    private MarketingMapper mapper;

    @Override
    public List<LotteryPrize> findByActivityId(Long activityId) {
        return mapper.selectLotteryPrizeByActivityId(activityId).stream()
                .map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public LotteryPrize findById(Long prizeId) {
        return toEntity(mapper.selectLotteryPrizeById(prizeId));
    }

    @Override
    public int casDeductStock(Long prizeId) {
        return mapper.casDeductLotteryPrizeStock(prizeId);
    }

    @Override
    public void save(LotteryPrize prize) {
        if (prize.getPrizeId() == null) {
            mapper.insertLotteryPrize(toPO(prize));
        } else {
            mapper.updateLotteryPrize(toPO(prize));
        }
    }

    private LotteryPrize toEntity(LotteryPrizePO p) {
        if (p == null) return null;
        return LotteryPrize.builder()
                .prizeId(p.getPrizeId()).activityId(p.getActivityId()).prizeType(p.getPrizeType())
                .prizeRefId(p.getPrizeRefId()).weight(p.getWeight()).totalStock(p.getTotalStock())
                .availableStock(p.getAvailableStock()).status(p.getStatus()).version(p.getVersion())
                .build();
    }

    private LotteryPrizePO toPO(LotteryPrize p) {
        return LotteryPrizePO.builder()
                .prizeId(p.getPrizeId()).activityId(p.getActivityId()).prizeType(p.getPrizeType())
                .prizeRefId(p.getPrizeRefId()).weight(p.getWeight()).totalStock(p.getTotalStock())
                .availableStock(p.getAvailableStock()).status(p.getStatus()).version(p.getVersion())
                .build();
    }
}
