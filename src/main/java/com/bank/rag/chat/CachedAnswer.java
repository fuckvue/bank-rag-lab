package com.bank.rag.chat;

import java.util.List;

public record CachedAnswer(
        String answer,
        String mode,
        List<Citation> citations,
        RetrievalInfo retrieval) {
}
