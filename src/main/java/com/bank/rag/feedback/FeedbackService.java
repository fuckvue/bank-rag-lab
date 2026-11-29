package com.bank.rag.feedback;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.bank.rag.common.ApiException;
import com.bank.rag.domain.ChatLog;
import com.bank.rag.domain.ChatLogRepository;
import com.bank.rag.domain.Feedback;
import com.bank.rag.domain.FeedbackRepository;
import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FeedbackService {

    private final FeedbackRepository feedbackRepository;
    private final ChatLogRepository chatLogRepository;

    public Feedback save(FeedbackRequest request) {
        if (request.rating() != 1 && request.rating() != -1) {
            throw ApiException.badRequest("rating 只能为 1（赞）或 -1（踩）");
        }
        chatLogRepository.findById(request.chatId())
                .orElseThrow(() -> ApiException.notFound("问答记录不存在: " + request.chatId()));
        Feedback feedback = new Feedback();
        feedback.setChatId(request.chatId());
        feedback.setRating(request.rating());
        feedback.setComment(request.comment() == null ? "" : request.comment().trim());
        feedback.setCreatedAt(LocalDateTime.now());
        return feedbackRepository.save(feedback);
    }

    public Map<String, Object> stats() {
        long up = feedbackRepository.countByRating(1);
        long down = feedbackRepository.countByRating(-1);
        long total = up + down;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("up", up);
        result.put("down", down);
        result.put("positiveRate", total == 0 ? 0 : Math.round(up * 1000.0 / total) / 10.0);
        return result;
    }

    public List<Map<String, Object>> badCases() {
        return feedbackRepository.findByRatingOrderByCreatedAtDesc(-1).stream()
                .limit(50)
                .map(feedback -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("feedback", feedback);
                    ChatLog chat = chatLogRepository.findById(feedback.getChatId()).orElse(null);
                    if (chat != null) {
                        item.put("question", chat.getQuestion());
                        item.put("answer", chat.getAnswer());
                        item.put("mode", chat.getMode());
                    }
                    return item;
                })
                .toList();
    }
}
