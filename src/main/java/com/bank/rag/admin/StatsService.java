package com.bank.rag.admin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.bank.rag.chat.LlmService;
import com.bank.rag.config.AppProperties;
import com.bank.rag.domain.ChatLogRepository;
import com.bank.rag.domain.KbDocument;
import com.bank.rag.domain.KbDocumentRepository;
import com.bank.rag.eval.EvalService;
import com.bank.rag.feedback.FeedbackService;
import com.bank.rag.retrieve.EmbeddingModel;
import com.bank.rag.retrieve.EsClient;
import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class StatsService {

    private final KbDocumentRepository documentRepository;
    private final ChatLogRepository chatLogRepository;
    private final EsClient esClient;
    private final EmbeddingModel embeddingModel;
    private final FeedbackService feedbackService;
    private final EvalService evalService;
    private final LlmService llmService;
    private final AppProperties props;

    public Map<String, Object> stats() {
        List<KbDocument> docs = documentRepository.findAll();
        Map<String, Long> domains = new LinkedHashMap<>();
        long chunks = 0;
        long failed = 0;
        for (KbDocument doc : docs) {
            domains.merge(doc.getDomain() == null ? "未分类" : doc.getDomain(), 1L, Long::sum);
            chunks += doc.getChunkCount();
            if ("FAILED".equals(doc.getStatus())) {
                failed++;
            }
        }
        long esCount = esClient.count();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documents", docs.size());
        result.put("chunks", esCount >= 0 ? esCount : chunks);
        result.put("failedDocuments", failed);
        result.put("domains", domains);
        result.put("chats", chatLogRepository.count());
        result.put("feedback", feedbackService.stats());
        result.put("llmEnabled", llmService.enabled());
        result.put("embedding", embeddingModel.name());
        result.put("esIndex", props.getEs().getIndex());
        result.put("esAvailable", esClient.ping());
        List<Map<String, Object>> evalRuns = evalService.history();
        result.put("latestEval", evalRuns.isEmpty() ? Map.of() : evalRuns.get(0));
        return result;
    }
}
