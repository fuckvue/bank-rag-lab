package com.bank.rag.ingest;

import com.bank.rag.config.AppProperties;
import lombok.RequiredArgsConstructor;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.mq", name = "enabled", havingValue = "true")
public class ReindexProducer {

    private final RabbitTemplate rabbitTemplate;
    private final AppProperties props;

    public void request() {
        rabbitTemplate.convertAndSend(props.getMq().getQueue(), "reindex");
    }
}
