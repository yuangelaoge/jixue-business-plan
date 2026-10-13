package com.jixue.backend.ai;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
public class AiConfig {

    @Bean(name = "aiWebClient")
    public WebClient aiWebClient() {
        return WebClient.builder()
                .baseUrl(AiDefaults.STUDENT_PRIMARY_BASE_URL)
                .codecs(c -> c.defaultCodecs().maxInMemorySize(8 * 1024 * 1024))
                .build();
    }
}
