package com.bank.rag.ingest;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.mq", name = "enabled", havingValue = "true")
public class ReindexConsumer {

    private final IngestService ingestService;
    private final ReindexStatus status;

    @RabbitListener(queues = "${app.mq.queue:kb.reindex}")
    public void onMessage(String message) {
        log.info("收到异步重建索引任务: {}", message);
        status.start();
        try {
            int count = ingestService.reindexAll();
            status.success(count);
            log.info("异步重建索引完成: {} 篇", count);
        } catch (Exception e) {
            status.fail(e);
            log.error("异步重建索引失败", e);
        }
    }
}
