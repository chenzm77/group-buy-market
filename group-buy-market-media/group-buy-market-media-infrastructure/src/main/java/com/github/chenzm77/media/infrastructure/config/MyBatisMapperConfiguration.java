package com.github.chenzm77.media.infrastructure.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

@Configuration
@MapperScan("com.github.chenzm77.media.infrastructure.dao.mapper")
public class MyBatisMapperConfiguration {
}
