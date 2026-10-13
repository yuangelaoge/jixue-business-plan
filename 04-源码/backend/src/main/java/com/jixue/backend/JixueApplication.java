package com.jixue.backend;

import com.jixue.backend.config.EnvFileLoader;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableAsync
@EnableScheduling
public class JixueApplication {
    public static void main(String[] args) {
        EnvFileLoader.load();
        SpringApplication.run(JixueApplication.class, args);
    }
}
