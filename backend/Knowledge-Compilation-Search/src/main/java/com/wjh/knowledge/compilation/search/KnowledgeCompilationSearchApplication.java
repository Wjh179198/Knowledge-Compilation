package com.wjh.knowledge.compilation.search;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients
public class KnowledgeCompilationSearchApplication {

    public static void main(String[] args) {
        SpringApplication.run(KnowledgeCompilationSearchApplication.class, args);
    }

}
