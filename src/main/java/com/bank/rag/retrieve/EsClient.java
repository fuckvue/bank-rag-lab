package com.bank.rag.retrieve;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.bank.rag.common.ApiException;
import com.bank.rag.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * 直接使用 Elasticsearch REST API，避免把检索细节藏在 ORM 里。
 * 索引同时保存 BM25 文本字段和 dense_vector，支持混合检索。
 */
@Slf4j
@Component
public class EsClient {

    private static final String MAPPING = """
            {
              "settings": {
                "number_of_shards": 1,
                "number_of_replicas": 0,
                "analysis": {
                  "analyzer": {
                    "bank_cjk": {
                      "type": "custom",
                      "tokenizer": "standard",
                      "filter": ["cjk_width", "lowercase", "cjk_bigram"]
                    }
                  }
                }
              },
              "mappings": {
                "properties": {
                  "doc_id":         {"type": "keyword"},
                  "chunk_id":       {"type": "keyword"},
                  "title":          {"type": "text", "analyzer": "bank_cjk", "fields": {"keyword": {"type": "keyword", "ignore_above": 256}}},
                  "heading":        {"type": "text", "analyzer": "bank_cjk"},
                  "content":        {"type": "text", "analyzer": "bank_cjk"},
                  "domain":         {"type": "keyword"},
                  "security_level": {"type": "keyword"},
                  "source":         {"type": "keyword"},
                  "effective_date": {"type": "date", "format": "yyyy-MM-dd||strict_date_optional_time"},
                  "chunk_index":    {"type": "integer"},
                  "embedding":      {"type": "dense_vector", "dims": 512}
                }
              }
            }
            """;

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final AppProperties props;

    public EsClient(RestClient esRestClient, ObjectMapper objectMapper, AppProperties props) {
        this.restClient = esRestClient;
        this.objectMapper = objectMapper;
        this.props = props;
    }

    private String index() {
        return props.getEs().getIndex();
    }

    public boolean ping() {
        try {
            restClient.get().uri("/").retrieve().toBodilessEntity();
            return true;
        } catch (Exception e) {
            log.warn("Elasticsearch 不可用: {}", e.getMessage());
            return false;
        }
    }

    public void ensureIndex() {
        try {
            restClient.head().uri("/" + index()).retrieve().toBodilessEntity();
            return;
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() != 404) {
                throw ApiException.unavailable("创建/检查 ES 索引失败: " + e.getMessage());
            }
        } catch (Exception e) {
            throw ApiException.unavailable("Elasticsearch 连接失败，请确认 9210 端口已启动: " + e.getMessage());
        }
        try {
            restClient.put().uri("/" + index())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(MAPPING)
                    .retrieve()
                    .toBodilessEntity();
            log.info("created ES index {}", index());
        } catch (Exception e) {
            throw ApiException.unavailable("创建 ES 索引失败: " + e.getMessage());
        }
    }

    public void bulkIndex(List<ChunkDocument> chunks) {
        if (chunks.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        try {
            for (ChunkDocument c : chunks) {
                sb.append("{\"index\":{\"_index\":\"")
                        .append(index())
                        .append("\",\"_id\":\"")
                        .append(c.chunkId())
                        .append("\"}}\n");
                sb.append(objectMapper.writeValueAsString(c)).append('\n');
            }
            String response = restClient.post()
                    .uri("/_bulk?refresh=true")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(sb.toString())
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(response == null ? "{}" : response);
            if (root.path("errors").asBoolean(false)) {
                List<String> errors = new ArrayList<>();
                root.path("items").forEach(item -> {
                    JsonNode error = item.path("index").path("error");
                    if (!error.isMissingNode()) {
                        errors.add(error.path("reason").asText());
                    }
                });
                throw ApiException.unavailable("ES 批量写入部分失败: " + String.join("; ", errors.subList(0, Math.min(3, errors.size()))));
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.unavailable("ES 写入失败: " + e.getMessage());
        }
    }

    public void deleteByDocId(String docId) {
        try {
            restClient.post()
                    .uri("/" + index() + "/_delete_by_query?refresh=true")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("query", Map.of("term", Map.of("doc_id", docId))))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.NotFound e) {
            log.debug("index {} not found, skip delete", index());
        } catch (Exception e) {
            log.warn("删除文档切片失败 docId={}: {}", docId, e.getMessage());
        }
    }

    public List<EsHit> searchBm25(String query, int size) {
        Map<String, Object> body = Map.of(
                "size", size,
                "_source", Map.of("excludes", List.of("embedding")),
                "query", Map.of("bool", Map.of(
                        "should", List.of(
                                Map.of("multi_match", Map.of(
                                        "query", query,
                                        "fields", List.of("title^2", "heading^3", "content"),
                                        "type", "most_fields"))),
                        "minimum_should_match", 1)));
        return search(body);
    }

    /**
     * 向量检索。实验环境使用 ES 7.6 的 script_score + cosineSimilarity 做暴力扫描，
     * 好处是镜像小、无额外依赖；数据量大时切换到 ES 8 的 knn / Qdrant / Milvus。
     */
    public List<EsHit> searchVector(float[] vector, int k) {
        List<Float> values = new ArrayList<>(vector.length);
        for (float v : vector) {
            values.add(v);
        }
        Map<String, Object> body = Map.of(
                "size", k,
                "_source", Map.of("excludes", List.of("embedding")),
                "query", Map.of("script_score", Map.of(
                        "query", Map.of("match_all", Map.of()),
                        "script", Map.of(
                                "source", "cosineSimilarity(params.query_vector, doc['embedding']) + 1.0",
                                "params", Map.of("query_vector", values)))));
        return search(body);
    }

    @SuppressWarnings("unchecked")
    private List<EsHit> search(Map<String, Object> body) {
        try {
            String json = objectMapper.writeValueAsString(body);
            String response = restClient.post()
                    .uri("/" + index() + "/_search")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json)
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(response == null ? "{}" : response);
            List<EsHit> hits = new ArrayList<>();
            for (JsonNode hit : root.path("hits").path("hits")) {
                JsonNode src = hit.path("_source");
                hits.add(new EsHit(
                        src.path("chunk_id").asText(),
                        src.path("doc_id").asText(),
                        src.path("title").asText(),
                        src.path("heading").asText(""),
                        src.path("content").asText(""),
                        src.path("domain").asText(""),
                        src.path("security_level").asText(""),
                        src.path("source").asText(""),
                        src.path("effective_date").asText(""),
                        src.path("chunk_index").asInt(0),
                        hit.path("_score").asDouble(0)));
            }
            return hits;
        } catch (HttpClientErrorException.NotFound e) {
            return List.of();
        } catch (Exception e) {
            throw ApiException.unavailable("ES 检索失败: " + e.getMessage());
        }
    }

    public long count() {
        try {
            String response = restClient.get().uri("/" + index() + "/_count").retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(response == null ? "{}" : response);
            return root.path("count").asLong(0);
        } catch (HttpClientErrorException.NotFound e) {
            return 0;
        } catch (Exception e) {
            log.warn("ES count failed: {}", e.getMessage());
            return -1;
        }
    }

    public Map<String, Long> domainStats() {
        Map<String, Long> result = new java.util.LinkedHashMap<>();
        try {
            Map<String, Object> body = Map.of(
                    "size", 0,
                    "aggs", Map.of("by_domain", Map.of("terms", Map.of("field", "domain", "size", 20))));
            String response = restClient.post()
                    .uri("/" + index() + "/_search")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(body))
                    .retrieve()
                    .body(String.class);
            JsonNode buckets = objectMapper.readTree(response == null ? "{}" : response)
                    .path("aggregations").path("by_domain").path("buckets");
            for (JsonNode b : buckets) {
                result.put(b.path("key").asText("未分类"), b.path("doc_count").asLong());
            }
        } catch (Exception e) {
            log.debug("domain aggregation failed: {}", e.getMessage());
        }
        return result;
    }
}
