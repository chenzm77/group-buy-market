package com.github.chenzm77.order.infrastructure.dao;

import com.github.chenzm77.order.infrastructure.dao.po.OrderCreateSagaPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OrderCreateSagaMapper {

    OrderCreateSagaPO selectByRequestId(@Param("requestId") String requestId);

    void insert(OrderCreateSagaPO po);

    /** CAS：推进 current_phase（from → to），version+1 */
    int updatePhaseCas(@Param("id") Long id,
                       @Param("fromPhase") String fromPhase,
                       @Param("toPhase") String toPhase,
                       @Param("version") Long version);

    /** 更新 Saga 状态（补偿/完成/失败） */
    void updateSaga(OrderCreateSagaPO po);

    /** 查询需要继续补偿的 Saga */
    List<OrderCreateSagaPO> selectCompensating();
}
