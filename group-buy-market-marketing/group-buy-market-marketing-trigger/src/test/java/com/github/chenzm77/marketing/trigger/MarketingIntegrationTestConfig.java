package com.github.chenzm77.marketing.trigger;

import com.github.chenzm77.marketing.app.service.HomepageWheelInvalidation;
import com.github.chenzm77.marketing.app.service.OrderCouponApplicationService;
import com.github.chenzm77.marketing.app.service.LotteryApplicationService;
import com.github.chenzm77.marketing.domain.lottery.service.LotteryDrawService;
import com.github.chenzm77.marketing.infrastructure.adapter.repository.*;
import com.github.chenzm77.marketing.infrastructure.cache.RedisHomepageWheelCache;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.util.segment.*;
import com.github.chenzm77.marketing.trigger.job.HomepageWheelInvalidationJob;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@TestConfiguration(proxyBeanMethods = false)
@EnableTransactionManagement
@MapperScan(basePackageClasses = MarketingMapper.class)
@Import({LotteryActivityRepositoryImpl.class, LotteryPrizeRepositoryImpl.class, DrawRecordRepositoryImpl.class,
        CouponTemplateRepositoryImpl.class, UserCouponRepositoryImpl.class, OrderCouponRepositoryImpl.class,
        OrderCouponApplicationService.class, SegmentIdGenerator.class,
        SegmentAllocator.class, LotteryDrawService.class, LotteryApplicationService.class, RedisHomepageWheelCache.class,
        HomepageWheelInvalidation.class, HomepageWheelInvalidationJob.class})
public class MarketingIntegrationTestConfig {
    @Bean DataSource dataSource() {
        return new DriverManagerDataSource(System.getenv("MARKETING_TEST_MYSQL_URL"),
                System.getenv().getOrDefault("MARKETING_TEST_MYSQL_USER", "root"), System.getenv("MARKETING_TEST_MYSQL_PASSWORD"));
    }

    @Bean PlatformTransactionManager transactionManager(DataSource source) {
        return new DataSourceTransactionManager(source);
    }

    @Bean SqlSessionFactory sqlSessionFactory(DataSource source) throws Exception {
        var factory = new SqlSessionFactoryBean();
        factory.setDataSource(source);
        var configuration = new org.apache.ibatis.session.Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        factory.setConfiguration(configuration);
        factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:mybatis/mapper/*Mapper.xml"));
        return factory.getObject();
    }

    @Bean(destroyMethod = "shutdown") RedissonClient redisClient() {
        Config config = new Config();
        config.useSingleServer().setAddress(System.getenv("MARKETING_TEST_REDIS_URL"));
        return Redisson.create(config);
    }
}
