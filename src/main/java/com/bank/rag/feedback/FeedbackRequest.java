package com.bank.rag.feedback;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record FeedbackRequest(
        @NotNull(message = "chatId 不能为空") Long chatId,
        @Min(value = -1, message = "rating 只能为 -1 或 1")
        @Max(value = 1, message = "rating 只能为 -1 或 1")
        int rating,
        String comment) {
}
