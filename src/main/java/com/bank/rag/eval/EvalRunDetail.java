package com.bank.rag.eval;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public record EvalRunDetail(
        Long id,
        LocalDateTime runAt,
        int caseCount,
        double recallAtK,
        double mrr,
        double coverage,
        double avgLatencyMs,
        List<CaseResult> cases) {
}
