package com.bank.rag.chat;

import java.util.List;

public record ChatResponse(
        Long chatId,
        String answer,
        String mode,
        List<Citation> citations,
        long latencyMs,
        boolean cached,
        RetrievalInfo retrieval) {
}
