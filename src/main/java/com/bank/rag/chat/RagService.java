package com.bank.rag.chat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.bank.rag.config.AppProperties;
import com.bank.rag.domain.ChatLog;
import com.bank.rag.domain.ChatLogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class RagService {

    private final AnswerEngine answerEngine;
    private final AnswerCache answerCache;
    private final ChatLogRepository chatLogRepository;
    private final ObjectMapper objectMapper;
    private final AppProperties props;

    public ChatResponse chat(ChatRequest request) {
        long start = System.currentTimeMillis();
        String question = request.question().trim();
        int topK = request.topK() == null ? props.getRetrieval().getTopK()
                : Math.max(1, Math.min(10, request.topK()));
        String sessionId = request.sessionId() == null || request.sessionId().isBlank()
                ? "s-" + UUID.randomUUID().toString().substring(0, 8)
                : request.sessionId().substring(0, Math.min(64, request.sessionId().length()));

        String cacheKey = answerCache.key(question, topK);
        Optional<CachedAnswer> cached = answerCache.get(cacheKey);
        if (cached.isPresent()) {
            CachedAnswer value = cached.get();
            ChatLog log = saveLog(sessionId, question, value.answer(), "cache", 0, value.citations());
            return new ChatResponse(log.getId(), value.answer(), value.mode(), value.citations(),
                    0, true, value.retrieval());
        }

        GeneratedAnswer generated = answerEngine.generate(question, topK);
        long latency = System.currentTimeMillis() - start;
        ChatLog log = saveLog(sessionId, question, generated.answer(), generated.mode(), latency, generated.citations());
        RetrievalInfo info = new RetrievalInfo(
                generated.retrieval().bm25Count(),
                generated.retrieval().knnCount(),
                generated.retrieval().docIds(),
                generated.retrieval().domain(),
                generated.retrieval().tookMs());
        ChatResponse response = new ChatResponse(log.getId(), generated.answer(), generated.mode(),
                generated.citations(), latency, false, info);
        answerCache.put(cacheKey, new CachedAnswer(generated.answer(), generated.mode(), generated.citations(), info));
        return response;
    }

    private ChatLog saveLog(String sessionId, String question, String answer, String mode,
                            long latency, List<Citation> citations) {
        ChatLog log = new ChatLog();
        log.setSessionId(sessionId);
        log.setQuestion(question);
        log.setAnswer(answer);
        log.setMode(mode);
        log.setLatencyMs(latency);
        log.setCreatedAt(LocalDateTime.now());
        try {
            log.setCitationsJson(objectMapper.writeValueAsString(citations));
        } catch (Exception e) {
            log.setCitationsJson("[]");
        }
        return chatLogRepository.save(log);
    }
}
