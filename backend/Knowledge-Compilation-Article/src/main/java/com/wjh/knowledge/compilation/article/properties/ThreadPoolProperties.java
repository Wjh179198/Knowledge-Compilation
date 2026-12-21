package com.wjh.knowledge.compilation.article.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@ConfigurationProperties(prefix = "spring.threadpool")
@Component
@Data
public class ThreadPoolProperties {

    private int coreSize;
    private int maxSize;
    private int keepAliveTime;
}
