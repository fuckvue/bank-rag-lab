package com.bank.rag.eval;

import java.util.List;

public record CaseResult(
        String id,
        String question,
        List<String> expectedDocIds,
        List<String> retrievedDocIds,
        double recall,
        double mrr,
        double coverage,
        List<String> missingKeywords,
        long latencyMs) {
}
