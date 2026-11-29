package com.bank.rag.chat;

import java.util.List;

import jakarta.validation.constraints.NotBlank;

public record ChatRequest(
        @NotBlank(message = "问题不能为空") String question,
        String sessionId,
        Integer topK) {
}
