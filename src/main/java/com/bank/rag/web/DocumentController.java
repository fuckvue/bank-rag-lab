package com.bank.rag.web;

import java.util.List;
import java.util.Map;

import com.bank.rag.common.ApiException;
import com.bank.rag.ingest.IngestService;
import com.bank.rag.ingest.ReindexProducer;
import com.bank.rag.ingest.ReindexStatus;
import com.bank.rag.retrieve.HybridRetriever;
import com.bank.rag.retrieve.RetrievalResult;
import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/kb")
@RequiredArgsConstructor
public class DocumentController {

    private final IngestService ingestService;
    private final HybridRetriever retriever;
    private final ReindexStatus reindexStatus;
    private final ObjectProvider<ReindexProducer> reindexProducer;

    @GetMapping("/documents")
    public List<DocumentView> documents() {
        return ingestService.list().stream()
                .map(doc -> new DocumentView(
                        doc.getId(),
                        doc.getTitle(),
                        doc.getDomain(),
                        doc.getSecurityLevel(),
                        doc.getSourceType(),
                        doc.getSourcePath(),
                        doc.getEffectiveDate(),
                        doc.getChunkCount(),
                        doc.getStatus(),
                        doc.getContent() == null ? 0 : doc.getContent().length(),
                        doc.getUpdatedAt()))
                .toList();
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DocumentView importFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "domain", required = false) String domain,
            @RequestParam(value = "securityLevel", required = false) String securityLevel) {
        var doc = ingestService.importFile(file, domain, securityLevel);
        return new DocumentView(doc.getId(), doc.getTitle(), doc.getDomain(), doc.getSecurityLevel(),
                doc.getSourceType(), doc.getSourcePath(), doc.getEffectiveDate(), doc.getChunkCount(),
                doc.getStatus(), doc.getContent() == null ? 0 : doc.getContent().length(), doc.getUpdatedAt());
    }

    @PostMapping("/reindex")
    public java.util.Map<String, Object> reindex() {
        int count = ingestService.reindexAll();
        return java.util.Map.of("reindexed", count);
    }

    /**
     * 通过 RabbitMQ 异步重建索引，避免大知识库重建时阻塞 HTTP 线程。
     * 需要 MQ_ENABLED=true；默认 compose 已开启。
     */
    @PostMapping("/reindex-async")
    public Map<String, Object> reindexAsync() {
        ReindexProducer producer = reindexProducer.getIfAvailable();
        if (producer == null) {
            throw ApiException.badRequest("RabbitMQ 未启用，请设置 MQ_ENABLED=true");
        }
        producer.request();
        return Map.of("queued", true, "status", reindexStatus.snapshot());
    }

    @GetMapping("/reindex-status")
    public Map<String, Object> reindexStatus() {
        return reindexStatus.snapshot();
    }

    @DeleteMapping("/documents/{id}")
    public java.util.Map<String, Object> delete(@PathVariable String id) {
        ingestService.delete(id);
        return java.util.Map.of("deleted", id);
    }

    @GetMapping("/search")
    public RetrievalResult search(@RequestParam("q") String q,
                                  @RequestParam(value = "topK", defaultValue = "5") int topK) {
        return retriever.retrieve(q, Math.max(1, Math.min(10, topK)));
    }

    @PostMapping("/seed")
    public java.util.Map<String, Object> seed() {
        int count = ingestService.seedIfNeeded();
        return java.util.Map.of("seeded", count);
    }
}
