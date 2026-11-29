package com.bank.rag.ingest;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class SeedRunner implements ApplicationRunner {

    private final IngestService ingestService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            int count = ingestService.seedIfNeeded();
            if (count > 0) {
                log.info("知识库种子数据导入完成：{} 篇", count);
            }
        } catch (Exception e) {
            log.warn("种子数据导入失败（不影响启动，可稍后调用 /api/kb/reindex）：{}", e.getMessage());
        }
    }
}
