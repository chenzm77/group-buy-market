package com.github.chenzm77.goods.infrastructure.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

@Configuration
@MapperScan("com.github.chenzm77.goods.infrastructure.dao.mapper")
public class MyBatisMapperConfiguration {
}
