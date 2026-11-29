package com.bank.rag.web;

import java.time.LocalDateTime;

public record DocumentView(
        String id,
        String title,
        String domain,
        String securityLevel,
        String sourceType,
        String sourcePath,
        String effectiveDate,
        int chunkCount,
        String status,
        int charCount,
        LocalDateTime updatedAt) {
}
