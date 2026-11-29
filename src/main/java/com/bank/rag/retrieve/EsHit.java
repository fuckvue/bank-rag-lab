package com.bank.rag.retrieve;

import java.util.List;

/**
 * Elasticsearch 返回的一个切片命中。score 为 ES 原始得分（BM25 或 kNN）。
 */
public record EsHit(
        String chunkId,
        String docId,
        String title,
        String heading,
        String content,
        String domain,
        String securityLevel,
        String source,
        String effectiveDate,
        int chunkIndex,
        double score) {

    public static EsHit empty() {
        return new EsHit("", "", "", "", "", "", "", "", "", 0, 0);
    }

    public List<String> tags() {
        return List.of(domain == null ? "" : domain, securityLevel == null ? "" : securityLevel);
    }
}
