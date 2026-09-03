package com.github.chenzm77.order.infrastructure.adapter.id;

import com.github.chenzm77.order.app.port.OrderIdGenerator;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderIdAllocMapper;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
/**
 * 数据库 ID 分配器：同一连接 INSERT ... ON DUPLICATE KEY UPDATE order_id = LAST_INSERT_ID(order_id)，
 * 随后读取同连接 LAST_INSERT_ID()。与首次 Process 插入处于同一 REQUIRES_NEW 事务。
 * 禁止复制 User 服务固定节点号 Snowflake；不使用 Redis INCR/AtomicLong。
 */
@Component
public class DatabaseOrderIdGenerator implements OrderIdGenerator {

    @Resource
    private OrderIdAllocMapper orderIdAllocMapper;

    @Override
    public Long allocate(String requestId) {
        long now = System.currentTimeMillis() / 1000;
        // MySQL 对 ON DUPLICATE KEY UPDATE 的 affectedRows 可能返回 0/1/2，
        // 不能用它判断分配是否成功；真正结果是同连接的 LAST_INSERT_ID()。
        orderIdAllocMapper.insertAlloc(requestId, now);
        // 读取同连接 LAST_INSERT_ID()：执行一条 SELECT LAST_INSERT_ID()（MyBatis 单连接内）
        Long orderId = readLastInsertId();
        if (orderId == null || orderId <= 0) {
            throw new IllegalStateException("orderId allocation failed for requestId=" + requestId);
        }
        return orderId;
    }

    private Long readLastInsertId() {
        // MyBatis SqlSession 同连接：通过一条 select 获取。这里复用分配器的连接语义由 Spring 事务保证。
        // 实现：在 Mapper 增加 selectLastInsertId()（见 XML 注释），此处委托。
        return orderIdAllocMapper.selectLastInsertId();
    }
}
