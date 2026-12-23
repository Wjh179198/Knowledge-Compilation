package com.wjh.knowledge.compilation.user;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@SpringBootApplication
@EnableTransactionManagement // 启用事务管理
@EnableDiscoveryClient // 启用服务发现
@EnableScheduling
@MapperScan("com.wjh.knowledge.compilation.user.mapper")
@EnableFeignClients(basePackages = "com.wjh.knowledge.compilation.user.client")
public class KnowledgeCompilationUserApplication {

    public static void main(String[] args) {
        SpringApplication.run(KnowledgeCompilationUserApplication.class, args);
    }

}
