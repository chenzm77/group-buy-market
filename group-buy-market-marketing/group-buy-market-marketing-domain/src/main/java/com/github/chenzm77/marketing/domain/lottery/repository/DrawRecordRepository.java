package com.github.chenzm77.marketing.domain.lottery.repository;

import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;

public interface DrawRecordRepository {

    DrawRecord findByRequestId(String requestId);

    void save(DrawRecord record);
}
