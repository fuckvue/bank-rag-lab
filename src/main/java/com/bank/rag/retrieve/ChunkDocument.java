package com.bank.rag.retrieve;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ChunkDocument(
        String docId,
        String chunkId,
        String title,
        String heading,
        String content,
        String domain,
        String securityLevel,
        String source,
        String effectiveDate,
        int chunkIndex,
        float[] embedding) {
}
