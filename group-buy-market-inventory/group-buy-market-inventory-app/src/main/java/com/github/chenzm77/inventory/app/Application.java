package com.github.chenzm77.inventory.app;

import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableDubbo
@EnableScheduling
@SpringBootApplication(scanBasePackages = "com.github.chenzm77.inventory")
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
