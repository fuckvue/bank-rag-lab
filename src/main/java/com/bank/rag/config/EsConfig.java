package com.bank.rag.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class EsConfig {

    @Bean
    public RestClient esRestClient(AppProperties props) {
        return RestClient.builder()
                .baseUrl(props.getEs().getUrl())
                .build();
    }
}
