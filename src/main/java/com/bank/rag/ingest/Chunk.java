package com.bank.rag.ingest;

public record Chunk(
        String chunkId,
        String docId,
        String title,
        String heading,
        String content,
        int index) {
}
