package com.github.chenzm77.goods.app.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "goods.search")
public class GoodsSearchProperties {

    private int pageSize = 20;
}
