package com.github.chenzm77.groupbuy.infrastructure.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

@Configuration
@MapperScan("com.github.chenzm77.groupbuy.infrastructure.dao.mapper")
public class MyBatisMapperConfiguration {
}
