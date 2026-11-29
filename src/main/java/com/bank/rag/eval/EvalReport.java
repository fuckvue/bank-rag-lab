package com.bank.rag.eval;

import java.util.List;

public record EvalReport(
        Long runId,
        int caseCount,
        double recallAtK,
        double mrr,
        double coverage,
        double avgLatencyMs,
        List<CaseResult> cases) {
}
