package com.wjh.knowledge.compilation.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

@SpringBootApplication
@EnableDiscoveryClient
public class KnowledgeCompilationGateWayApplication {

    public static void main(String[] args) {
        SpringApplication.run(KnowledgeCompilationGateWayApplication.class, args);
    }

}
