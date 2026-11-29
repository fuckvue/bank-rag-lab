package com.bank.rag.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.bank.rag.retrieve.HybridRetriever;
import com.bank.rag.retrieve.RankedHit;
import com.bank.rag.retrieve.RetrievalResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AnswerEngine {

    private final HybridRetriever retriever;
    private final PromptBuilder promptBuilder;
    private final LlmService llmService;
    private final ExtractiveAnswerer extractiveAnswerer;

    public GeneratedAnswer generate(String question, int topK) {
        RetrievalResult retrieval = retriever.retrieve(question, topK);
        List<Citation> citations = toCitations(retrieval.hits());
        if (retrieval.isEmpty()) {
            return new GeneratedAnswer(extractiveAnswerer.noContext(question), "no-context", citations, retrieval);
        }
        Optional<String> llm = llmService.chat(
                PromptBuilder.SYSTEM_PROMPT,
                promptBuilder.userPrompt(question, retrieval.hits()));
        if (llm.isPresent()) {
            return new GeneratedAnswer(llm.get(), "llm", citations, retrieval);
        }
        String answer = extractiveAnswerer.answer(question, retrieval.hits(), retrieval.terms());
        String mode = llmService.enabled() ? "extractive-fallback" : "extractive";
        return new GeneratedAnswer(answer, mode, citations, retrieval);
    }

    public List<Citation> toCitations(List<RankedHit> hits) {
        List<Citation> citations = new ArrayList<>();
        for (int i = 0; i < hits.size(); i++) {
            RankedHit hit = hits.get(i);
            citations.add(new Citation(
                    i + 1,
                    hit.hit().docId(),
                    hit.hit().chunkId(),
                    hit.hit().title(),
                    hit.hit().heading(),
                    hit.snippet(180),
                    Math.round(hit.rerankScore() * 1000.0) / 1000.0,
                    hit.hit().source(),
                    hit.hit().effectiveDate()));
        }
        return citations;
    }
}
