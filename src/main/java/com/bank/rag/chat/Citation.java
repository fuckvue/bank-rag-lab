package com.bank.rag.chat;

import java.util.List;

public record Citation(
        int index,
        String docId,
        String chunkId,
        String title,
        String heading,
        String snippet,
        double score,
        String source,
        String effectiveDate) {
}
