package com.bank.rag.config;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(prefix = "app.mq", name = "enabled", havingValue = "true")
public class RabbitConfig {

    @Bean
    public Queue bankRagQueue(AppProperties props) {
        return QueueBuilder.durable(props.getMq().getQueue()).build();
    }
}
