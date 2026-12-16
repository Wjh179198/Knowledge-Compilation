package com.wjh.knowledge.compilation.search;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

@SpringBootApplication
@EnableDiscoveryClient
public class KnowledgeCompilationSearchApplication {

    public static void main(String[] args) {
        SpringApplication.run(KnowledgeCompilationSearchApplication.class, args);
    }

}
