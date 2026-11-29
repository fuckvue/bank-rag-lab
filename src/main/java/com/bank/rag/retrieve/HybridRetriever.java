package com.bank.rag.retrieve;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.bank.rag.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

/**
 * 混合检索：BM25（关键词/精确匹配）+ kNN（向量/近义表达）→ RRF 融合 → 轻量重排。
 *
 * RRF 公式：score = Σ weight_i / (k + rank_i)
 * 这样不需要把 BM25 分数和余弦相似度硬凑到同一量纲。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HybridRetriever {

    private final EsClient esClient;
    private final EmbeddingModel embeddingModel;
    private final QueryAnalyzer queryAnalyzer;
    private final AppProperties props;

    public RetrievalResult retrieve(String question) {
        return retrieve(question, props.getRetrieval().getTopK());
    }

    public RetrievalResult retrieve(String question, int topK) {
        long start = System.currentTimeMillis();
        String expanded = queryAnalyzer.expand(question);
        String domain = queryAnalyzer.detectDomain(question);
        List<String> terms = queryAnalyzer.terms(question);

        List<EsHit> bm25 = esClient.searchBm25(expanded, props.getRetrieval().getBm25Size());
        List<EsHit> knn = esClient.searchVector(embeddingModel.embed(expanded), props.getRetrieval().getKnnSize());

        Map<String, Fused> fused = new LinkedHashMap<>();
        int rrfK = props.getRetrieval().getRrfK();
        for (int i = 0; i < bm25.size(); i++) {
            EsHit hit = bm25.get(i);
            Fused f = fused.computeIfAbsent(hit.chunkId(), id -> new Fused(hit));
            f.bm25Rank = i + 1;
            f.score += 0.65 / (rrfK + i + 1);
        }
        for (int i = 0; i < knn.size(); i++) {
            EsHit hit = knn.get(i);
            Fused f = fused.computeIfAbsent(hit.chunkId(), id -> new Fused(hit));
            f.knnRank = i + 1;
            f.score += 0.35 / (rrfK + i + 1);
        }

        List<Fused> candidates = new ArrayList<>(fused.values());
        double max = candidates.stream().mapToDouble(f -> f.score).max().orElse(1.0);
        for (Fused f : candidates) {
            f.rerank = f.score / (max == 0 ? 1.0 : max) + boost(f.hit, question, domain, terms);
        }
        candidates.sort(Comparator.comparingDouble((Fused f) -> f.rerank).reversed());

        List<RankedHit> ranked = new ArrayList<>();
        Map<String, Integer> perDoc = new LinkedHashMap<>();
        double cutoff = candidates.isEmpty() ? 0 : candidates.get(0).rerank * 0.45;
        for (Fused f : candidates) {
            if (!ranked.isEmpty() && f.rerank < cutoff) {
                continue;
            }
            int count = perDoc.getOrDefault(f.hit.docId(), 0);
            if (count >= 2) {
                continue;
            }
            perDoc.put(f.hit.docId(), count + 1);
            ranked.add(new RankedHit(f.hit, f.score, f.rerank, f.bm25Rank, f.knnRank));
            if (ranked.size() >= topK) {
                break;
            }
        }
        long took = System.currentTimeMillis() - start;
        log.debug("retrieve '{}' bm25={} knn={} fused={} top={} took={}ms",
                question, bm25.size(), knn.size(), fused.size(), ranked.size(), took);
        return new RetrievalResult(ranked, bm25.size(), knn.size(), domain, terms, took);
    }

    private double boost(EsHit hit, String question, String domain, List<String> terms) {
        String title = hit.title() == null ? "" : hit.title();
        String heading = hit.heading() == null ? "" : hit.heading();
        String content = hit.content() == null ? "" : hit.content();
        double boost = 0;
        if (!domain.isBlank() && domain.equals(hit.domain())) {
            boost += 0.08;
        }
        if (content.contains(question)) {
            boost += 0.08;
        }
        int titleHits = 0;
        int headingHits = 0;
        int contentHits = 0;
        for (String term : terms) {
            if (term.length() < 2) {
                continue;
            }
            if (title.contains(term)) {
                titleHits++;
            }
            if (heading.contains(term)) {
                headingHits++;
            }
            if (content.contains(term)) {
                contentHits++;
            }
        }
        boost += Math.min(0.10, titleHits * 0.02);
        boost += Math.min(0.06, headingHits * 0.015);
        boost += Math.min(0.03, contentHits * 0.005);
        return boost;
    }

    private static final class Fused {
        private final EsHit hit;
        private int bm25Rank = Integer.MAX_VALUE;
        private int knnRank = Integer.MAX_VALUE;
        private double score;
        private double rerank;

        private Fused(EsHit hit) {
            this.hit = hit;
        }
    }
}
