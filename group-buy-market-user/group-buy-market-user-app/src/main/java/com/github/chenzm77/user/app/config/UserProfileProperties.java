package com.github.chenzm77.user.app.config;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "user.profile")
public class UserProfileProperties {


    /** 新用户默认头像 URL */
    private String defaultAvatarUrl = "https://static.group-buy-market.com/default-avatar.png";
}
