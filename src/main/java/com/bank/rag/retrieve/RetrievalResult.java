package com.bank.rag.retrieve;

import java.util.List;

public record RetrievalResult(
        List<RankedHit> hits,
        int bm25Count,
        int knnCount,
        String domain,
        List<String> terms,
        long tookMs) {

    public List<String> docIds() {
        return hits.stream().map(h -> h.hit().docId()).distinct().toList();
    }

    public boolean isEmpty() {
        return hits.isEmpty();
    }
}
