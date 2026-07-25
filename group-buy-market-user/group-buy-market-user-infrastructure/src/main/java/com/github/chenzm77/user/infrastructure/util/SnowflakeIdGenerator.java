package com.github.chenzm77.user.infrastructure.util;

import org.springframework.stereotype.Component;

/**
 * 雪花算法（Snowflake）ID 生成器。
 * <p>
 * 生成的 64 位 long 型 ID 结构如下（从高位到低位）：
 * <ul>
 *   <li>1 bit：符号位，固定为 0（ID 为正数）</li>
 *   <li>41 bits：时间戳（毫秒级），可支持约 69 年（从自定义起始时间开始）</li>
 *   <li>5 bits：数据中心 ID（datacenterId），支持 0~31</li>
 *   <li>5 bits：工作机器 ID（workerId），支持 0~31</li>
 *   <li>12 bits：序列号（同一毫秒内生成的序号），支持 0~4095</li>
 * </ul>
 * <p>
 * 此实现参考了 Twitter 原生算法，适合在分布式环境中生成唯一 ID。
 * 注意：使用时需确保每个节点拥有唯一的 workerId 和 datacenterId。
 * </p>
 *
 * @author your-name
 * @since 1.0
 */
@Component
public class SnowflakeIdGenerator {

    // ---------- 常量定义 ----------

    /** 起始时间戳（毫秒），这里使用 Twitter 原版的 2010-11-04 09:42:54.657，可根据项目需要调整。 */
    private final long twepoch = 1288834974657L;

    /** 机器 ID 所占的位数（5 bits，支持 0~31） */
    private final long workerIdBits = 5L;
    /** 数据中心 ID 所占的位数（5 bits，支持 0~31） */
    private final long datacenterIdBits = 5L;
    /** 最大机器 ID 值（31） */
    private final long maxWorkerId = ~(-1L << workerIdBits);
    /** 最大数据中心 ID 值（31） */
    private final long maxDatacenterId = ~(-1L << datacenterIdBits);
    /** 序列号所占的位数（12 bits，支持 0~4095） */
    private final long sequenceBits = 12L;

    // ---------- 位移偏移量 ----------

    /** 机器 ID 左移位数（12） */
    private final long workerIdShift = sequenceBits;
    /** 数据中心 ID 左移位数（17 = 12 + 5） */
    private final long datacenterIdShift = sequenceBits + workerIdBits;
    /** 时间戳左移位数（22 = 12 + 5 + 5） */
    private final long timestampLeftShift = sequenceBits + workerIdBits + datacenterIdBits;

    /** 序列号掩码（4095，用于保证序列号不超过 12 bits） */
    private final long sequenceMask = ~(-1L << sequenceBits);

    // ---------- 实例属性 ----------

    /** 工作机器 ID（由外部传入或默认配置） */
    private final long workerId;
    /** 数据中心 ID（由外部传入或默认配置） */
    private final long datacenterId;
    /** 毫秒内的当前序列号 */
    private long sequence = 0L;
    /** 上次生成 ID 的时间戳 */
    private long lastTimestamp = -1L;

    // ---------- 构造方法 ----------

    /**
     * 默认构造方法，使用 workerId=1, datacenterId=1。
     * 在生产环境中，建议通过配置注入唯一的 workerId 和 datacenterId。
     */
    public SnowflakeIdGenerator() {
        this(1, 1);
    }

    /**
     * 构造方法，指定工作机器 ID 和数据中心 ID。
     *
     * @param workerId     工作机器 ID（0~31）
     * @param datacenterId 数据中心 ID（0~31）
     * @throws IllegalArgumentException 如果 ID 超出范围
     */
    public SnowflakeIdGenerator(long workerId, long datacenterId) {
        if (workerId > maxWorkerId || workerId < 0) {
            throw new IllegalArgumentException("workerId out of range");
        }
        if (datacenterId > maxDatacenterId || datacenterId < 0) {
            throw new IllegalArgumentException("datacenterId out of range");
        }
        this.workerId = workerId;
        this.datacenterId = datacenterId;
    }

    // ---------- 核心方法 ----------

    /**
     * 生成下一个唯一 ID（线程安全）。
     * <p>
     * 流程：
     * 1. 获取当前时间戳。
     * 2. 如果时间戳小于上次记录，说明发生了时钟回拨，抛出异常（可根据需要增强处理）。
     * 3. 如果时间戳与上次相同，则增加序列号；如果序列号溢出，则等待下一毫秒。
     * 4. 如果时间戳不同，重置序列号。
     * 5. 组合时间戳、数据中心 ID、工作机器 ID 和序列号生成最终 ID。
     *
     * @return 64 位唯一 ID
     * @throws RuntimeException 如果发生时钟回拨（此处为简化处理，生产环境建议做更精细的容错）
     */
    public synchronized long nextId() {
        long timestamp = timeGen();

        // 处理时钟回拨（简单抛异常，实际生产中可考虑等待或使用备用方案）
        if (timestamp < lastTimestamp) {
            throw new RuntimeException("Clock moved backwards");
        }

        // 同一毫秒内
        if (lastTimestamp == timestamp) {
            sequence = (sequence + 1) & sequenceMask;
            // 如果序列号溢出（超过 4095），等待下一毫秒
            if (sequence == 0) {
                timestamp = tilNextMillis(lastTimestamp);
            }
        } else {
            // 不同毫秒，重置序列号
            sequence = 0L;
        }

        lastTimestamp = timestamp;

        // 拼接最终的 ID
        return ((timestamp - twepoch) << timestampLeftShift)
                | (datacenterId << datacenterIdShift)
                | (workerId << workerIdShift)
                | sequence;
    }

    /**
     * 等待直到下一毫秒（死循环直到时间戳改变）。
     * @param lastTimestamp 上次生成的时间戳
     * @return 当前时间戳（已经大于 lastTimestamp）
     */
    private long tilNextMillis(long lastTimestamp) {
        long timestamp = timeGen();
        while (timestamp <= lastTimestamp) {
            timestamp = timeGen();
        }
        return timestamp;
    }

    /**
     * 获取当前系统时间戳（毫秒）。
     *
     * @return 当前时间戳
     */
    private long timeGen() {
        return System.currentTimeMillis();
    }
}