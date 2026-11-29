package com.bank.rag.ingest;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

@Component
public class ReindexStatus {

    private boolean running;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private int lastCount;
    private String lastError;

    public synchronized void start() {
        running = true;
        startedAt = LocalDateTime.now();
        finishedAt = null;
        lastError = null;
    }

    public synchronized void success(int count) {
        running = false;
        lastCount = count;
        finishedAt = LocalDateTime.now();
    }

    public synchronized void fail(Exception e) {
        running = false;
        lastError = e.getMessage();
        finishedAt = LocalDateTime.now();
    }

    public synchronized Map<String, Object> snapshot() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("running", running);
        map.put("startedAt", startedAt);
        map.put("finishedAt", finishedAt);
        map.put("lastCount", lastCount);
        map.put("lastError", lastError);
        return map;
    }
}
