package com.bank.rag.eval;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record GoldenCase(
        String id,
        String question,
        @JsonProperty("expected_doc_ids") List<String> expectedDocIds,
        List<String> keywords,
        String category) {
}
