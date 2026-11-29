package com.bank.rag.ingest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import com.bank.rag.common.ApiException;
import com.bank.rag.config.AppProperties;
import com.bank.rag.domain.KbDocument;
import com.bank.rag.domain.KbDocumentRepository;
import com.bank.rag.retrieve.ChunkDocument;
import com.bank.rag.retrieve.EmbeddingModel;
import com.bank.rag.retrieve.EsClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Service
@RequiredArgsConstructor
public class IngestService {

    private final KbDocumentRepository documentRepository;
    private final DocumentChunker chunker;
    private final DocParser docParser;
    private final EsClient esClient;
    private final EmbeddingModel embeddingModel;
    private final ObjectMapper objectMapper;
    private final AppProperties props;

    public record DocInput(
            String docId,
            String title,
            String content,
            String domain,
            String securityLevel,
            String sourceType,
            String sourcePath,
            String effectiveDate) {
    }

    public KbDocument importDocument(DocInput input) {
        if (input.title() == null || input.title().isBlank()) {
            throw ApiException.badRequest("文档标题不能为空");
        }
        if (input.content() == null || input.content().isBlank()) {
            throw ApiException.badRequest("文档内容不能为空");
        }
        String checksum = sha256(input.content()).substring(0, 16);
        String docId = input.docId() == null || input.docId().isBlank() ? "upload-" + checksum : input.docId().trim();

        Optional<KbDocument> existing = documentRepository.findById(docId);
        if (existing.isPresent() && checksum.equals(existing.get().getChecksum())
                && "READY".equals(existing.get().getStatus())) {
            log.info("document {} unchanged, skip", docId);
            return existing.get();
        }

        KbDocument doc = existing.orElseGet(KbDocument::new);
        doc.setId(docId);
        doc.setTitle(input.title().trim());
        doc.setDomain(defaultIfBlank(input.domain(), "未分类"));
        doc.setSecurityLevel(defaultIfBlank(input.securityLevel(), "内部"));
        doc.setSourceType(defaultIfBlank(input.sourceType(), "manual"));
        doc.setSourcePath(defaultIfBlank(input.sourcePath(), ""));
        doc.setVersion("v1");
        doc.setEffectiveDate(defaultIfBlank(input.effectiveDate(), ""));
        doc.setChecksum(checksum);
        doc.setContent(input.content());
        doc.setStatus("INDEXING");
        doc.setCreatedAt(existing.map(KbDocument::getCreatedAt).orElse(LocalDateTime.now()));
        doc.setUpdatedAt(LocalDateTime.now());
        documentRepository.save(doc);

        try {
            indexDocument(doc, doc.getEffectiveDate());
            doc.setStatus("READY");
            doc.setUpdatedAt(LocalDateTime.now());
            documentRepository.save(doc);
            return doc;
        } catch (RuntimeException e) {
            doc.setStatus("FAILED");
            documentRepository.save(doc);
            throw e;
        }
    }

    private void indexDocument(KbDocument doc, String effectiveDate) {
        esClient.ensureIndex();
        esClient.deleteByDocId(doc.getId());
        List<Chunk> chunks = chunker.chunk(doc.getId(), doc.getTitle(), doc.getContent());
        List<ChunkDocument> documents = new ArrayList<>(chunks.size());
        for (Chunk chunk : chunks) {
            String embeddingText = doc.getTitle() + "\n" + chunk.heading() + "\n" + chunk.content();
            documents.add(new ChunkDocument(
                    doc.getId(),
                    chunk.chunkId(),
                    doc.getTitle(),
                    chunk.heading(),
                    chunk.content(),
                    doc.getDomain(),
                    doc.getSecurityLevel(),
                    doc.getSourcePath(),
                    effectiveDate == null ? "" : effectiveDate,
                    chunk.index(),
                    embeddingModel.embed(embeddingText)));
        }
        esClient.bulkIndex(documents);
        doc.setChunkCount(documents.size());
        log.info("indexed doc {} -> {} chunks", doc.getId(), documents.size());
    }

    public KbDocument importFile(MultipartFile file, String domain, String securityLevel) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("请选择文件");
        }
        String filename = file.getOriginalFilename() == null ? "upload" : file.getOriginalFilename();
        try {
            String text = docParser.parse(filename, file.getBytes());
            String title = filename.replaceAll("\\.[^.]+$", "");
            String docId = "upload-" + sha256(filename + text).substring(0, 12);
            return importDocument(new DocInput(docId, title, text, domain, securityLevel,
                    "upload", filename, ""));
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.badRequest("读取上传文件失败: " + e.getMessage());
        }
    }

    public List<KbDocument> list() {
        return documentRepository.findAllByOrderByUpdatedAtDesc();
    }

    public void delete(String docId) {
        documentRepository.deleteById(docId);
        esClient.deleteByDocId(docId);
    }

    public int reindexAll() {
        esClient.ensureIndex();
        List<KbDocument> docs = documentRepository.findAll();
        for (KbDocument doc : docs) {
            doc.setStatus("INDEXING");
            documentRepository.save(doc);
            try {
                indexDocument(doc, doc.getEffectiveDate());
                doc.setStatus("READY");
            } catch (Exception e) {
                log.error("reindex failed doc={}", doc.getId(), e);
                doc.setStatus("FAILED");
            }
            doc.setUpdatedAt(LocalDateTime.now());
            documentRepository.save(doc);
        }
        return docs.size();
    }

    /**
     * 首次启动时导入种子语料。优先读文件，其次读 classpath，方便 jar 独立运行。
     */
    public int seedIfNeeded() {
        if (documentRepository.count() > 0) {
            if (esClient.count() <= 0) {
                log.warn("MySQL has documents but ES index is empty, reindexing...");
                return reindexAll();
            }
            return 0;
        }
        String jsonl = readSeed();
        if (jsonl == null || jsonl.isBlank()) {
            log.warn("seed docs not found at {} or classpath:seed/docs.jsonl", props.getSeedPath());
            return 0;
        }
        int count = 0;
        for (String line : jsonl.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                JsonNode node = objectMapper.readTree(line);
                importDocument(new DocInput(
                        node.path("doc_id").asText(),
                        node.path("title").asText(),
                        node.path("content").asText(),
                        node.path("domain").asText("未分类"),
                        node.path("security_level").asText("内部"),
                        "seed",
                        node.path("source").asText("seed"),
                        node.path("effective_date").asText("")));
                count++;
            } catch (Exception e) {
                log.warn("seed line failed: {}", e.getMessage());
            }
        }
        log.info("seeded {} documents", count);
        return count;
    }

    private String readSeed() {
        try {
            java.nio.file.Path path = java.nio.file.Path.of(props.getSeedPath());
            if (java.nio.file.Files.exists(path)) {
                return java.nio.file.Files.readString(path, StandardCharsets.UTF_8);
            }
            ClassPathResource resource = new ClassPathResource("seed/docs.jsonl");
            if (resource.exists()) {
                return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            log.warn("read seed failed: {}", e.getMessage());
        }
        return null;
    }

    private String defaultIfBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
