package com.bank.rag.chat;

import java.util.List;

import com.bank.rag.retrieve.RetrievalResult;

public record GeneratedAnswer(
        String answer,
        String mode,
        List<Citation> citations,
        RetrievalResult retrieval) {
}
