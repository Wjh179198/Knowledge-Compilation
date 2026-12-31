package com.wjh.knowledge.compilation.chat;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@SpringBootApplication
@EnableDiscoveryClient
@EnableTransactionManagement
@EnableFeignClients
public class KnowledgeCompilationChatApplication {

    public static void main(String[] args) {
        SpringApplication.run(KnowledgeCompilationChatApplication.class, args);
    }

}
