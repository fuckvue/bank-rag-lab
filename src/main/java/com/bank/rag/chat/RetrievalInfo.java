package com.bank.rag.chat;

import java.util.List;

public record RetrievalInfo(
        int bm25Count,
        int knnCount,
        List<String> docIds,
        String domain,
        long retrievalMs) {
}
