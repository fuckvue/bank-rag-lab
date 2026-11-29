package com.bank.rag.eval;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.bank.rag.chat.AnswerEngine;
import com.bank.rag.chat.ExtractiveAnswerer;
import com.bank.rag.common.ApiException;
import com.bank.rag.config.AppProperties;
import com.bank.rag.domain.EvalRun;
import com.bank.rag.domain.EvalRunRepository;
import com.bank.rag.retrieve.HybridRetriever;
import com.bank.rag.retrieve.RetrievalResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EvalService {

    private final HybridRetriever retriever;
    private final ExtractiveAnswerer extractiveAnswerer;
    private final AnswerEngine answerEngine;
    private final EvalRunRepository evalRunRepository;
    private final ObjectMapper objectMapper;
    private final AppProperties props;

    public List<GoldenCase> golden() {
        String jsonl = readGolden();
        if (jsonl == null || jsonl.isBlank()) {
            throw ApiException.unavailable("Golden Dataset 未找到，请检查 " + props.getGoldenPath());
        }
        List<GoldenCase> cases = new ArrayList<>();
        for (String line : jsonl.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                cases.add(objectMapper.readValue(line, GoldenCase.class));
            } catch (Exception e) {
                log.warn("golden line parse failed: {}", e.getMessage());
            }
        }
        return cases;
    }

    public EvalReport run(int limit, boolean useLlm) {
        List<GoldenCase> all = golden();
        if (all.isEmpty()) {
            throw ApiException.badRequest("Golden Dataset 为空");
        }
        int size = limit <= 0 ? all.size() : Math.min(limit, all.size());
        List<GoldenCase> cases = all.subList(0, size);
        List<CaseResult> results = new ArrayList<>();
        double recallSum = 0;
        double mrrSum = 0;
        double coverageSum = 0;
        long latencySum = 0;

        for (GoldenCase c : cases) {
            long start = System.currentTimeMillis();
            RetrievalResult retrieval = retriever.retrieve(c.question(), 5);
            List<String> retrieved = retrieval.docIds();
            double recall = c.expectedDocIds().stream().anyMatch(retrieved::contains) ? 1.0 : 0.0;
            double mrr = 0;
            for (int i = 0; i < retrieved.size(); i++) {
                if (c.expectedDocIds().contains(retrieved.get(i))) {
                    mrr = 1.0 / (i + 1);
                    break;
                }
            }
            String answer = useLlm && answerEngine != null
                    ? answerEngine.generate(c.question(), 5).answer()
                    : extractiveAnswerer.answer(c.question(), retrieval.hits(), retrieval.terms());
            List<String> missing = new ArrayList<>();
            for (String keyword : c.keywords()) {
                if (!answer.contains(keyword)) {
                    missing.add(keyword);
                }
            }
            double coverage = c.keywords().isEmpty() ? 1.0 : (c.keywords().size() - missing.size()) * 1.0 / c.keywords().size();
            long latency = System.currentTimeMillis() - start;
            results.add(new CaseResult(c.id(), c.question(), c.expectedDocIds(), retrieved,
                    recall, mrr, coverage, missing, latency));
            recallSum += recall;
            mrrSum += mrr;
            coverageSum += coverage;
            latencySum += latency;
        }

        double recall = recallSum / results.size();
        double mrr = mrrSum / results.size();
        double coverage = coverageSum / results.size();
        double avgLatency = latencySum * 1.0 / results.size();
        EvalRun run = new EvalRun();
        run.setRunAt(LocalDateTime.now());
        run.setCaseCount(results.size());
        run.setRecallAtK(round(recall));
        run.setMrr(round(mrr));
        run.setCoverage(round(coverage));
        run.setAvgLatencyMs(round(avgLatency));
        try {
            run.setDetailJson(objectMapper.writeValueAsString(results));
        } catch (Exception e) {
            run.setDetailJson("[]");
        }
        run = evalRunRepository.save(run);
        return new EvalReport(run.getId(), results.size(), round(recall), round(mrr), round(coverage),
                round(avgLatency), results);
    }

    public List<Map<String, Object>> history() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (EvalRun run : evalRunRepository.findTop10ByOrderByRunAtDesc()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", run.getId());
            item.put("runAt", run.getRunAt());
            item.put("caseCount", run.getCaseCount());
            item.put("recallAtK", run.getRecallAtK());
            item.put("mrr", run.getMrr());
            item.put("coverage", run.getCoverage());
            item.put("avgLatencyMs", run.getAvgLatencyMs());
            list.add(item);
        }
        return list;
    }

    public EvalRunDetail detail(Long id) {
        EvalRun run = evalRunRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("评测记录不存在: " + id));
        List<CaseResult> cases = new ArrayList<>();
        try {
            CaseResult[] parsed = objectMapper.readValue(run.getDetailJson(), CaseResult[].class);
            cases = List.of(parsed);
        } catch (Exception e) {
            log.warn("parse eval detail failed: {}", e.getMessage());
        }
        return new EvalRunDetail(run.getId(), run.getRunAt(), run.getCaseCount(), run.getRecallAtK(),
                run.getMrr(), run.getCoverage(), run.getAvgLatencyMs(), cases);
    }

    private String readGolden() {
        try {
            Path path = Path.of(props.getGoldenPath());
            if (Files.exists(path)) {
                return Files.readString(path, StandardCharsets.UTF_8);
            }
            ClassPathResource resource = new ClassPathResource("eval/golden-set.jsonl");
            if (resource.exists()) {
                return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            log.warn("read golden failed: {}", e.getMessage());
        }
        return null;
    }

    private double round(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }
}
