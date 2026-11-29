package com.bank.rag.rtf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.bank.rag.common.ApiException;
import com.bank.rag.ingest.IngestService;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 读取 rtf-lake 的 MySQL 源库（rtf-writer-local 监听的那个库）。
 *
 * 生产环境把 app.rtf.url 指向真实 MySQL 即可；表结构与 rtf-lake 的
 * binlog.properties / spark_rtf.properties 对齐：
 *   test.test_usermessage(id,name,age)
 *   test.test_studentscore(id,name,score)
 *   test.kb_document(doc_id,title,content,...)  ← 我们扩展的知识表
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "app.rtf", name = "enabled", havingValue = "true")
public class RtfSourceService {

    private final JdbcTemplate jdbc;
    private final IngestService ingestService;

    public RtfSourceService(RtfJdbcProvider jdbcProvider, IngestService ingestService) {
        this.jdbc = jdbcProvider.jdbc();
        this.ingestService = ingestService;
    }

    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", true);
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            result.put("connected", true);
            List<String> tables = tableNames();
            result.put("tableCount", tables.size());
            result.put("tables", tables);
            result.put("kbDocuments", count("kb_document"));
        } catch (Exception e) {
            result.put("connected", false);
            result.put("error", e.getMessage());
        }
        return result;
    }

    public List<Map<String, Object>> tables() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (String table : tableNames()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", table);
            item.put("rows", count(table));
            item.put("columns", columns(table));
            result.add(item);
        }
        return result;
    }

    public Map<String, Object> preview(String table, int limit) {
        String safe = safeTable(table);
        int size = Math.max(1, Math.min(100, limit));
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM `" + safe + "` LIMIT " + size);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("table", safe);
        result.put("columns", columns(safe));
        result.put("rows", rows);
        return result;
    }

    /**
     * 演示：直接改 RTF 源库的 kb_document，让 binlog 监听器自动捕获并同步到 RAG。
     * 这条链路模拟“业务系统改制度库 → RTF 采集 → 知识库更新”。
     */
    public Map<String, Object> demoUpdate() {
        String content = """
                # RTF实时数据湖接入规范（2026-07 修订）

                ## 本次修订

                RTF 实时数据默认保留 7 天，历史数据仍由离线表提供。此变更从 2026 年 7 月起生效。

                ## 接入方式

                RTF 支持 MySQL binlog 和 Kafka 两种数据源。MySQL 必须开启 log-bin，binlog-format 设置为 ROW，server_id 唯一。

                ## 消息格式

                RTF 消息包含 mid、db、tb、ts、opt、src、cur 七个字段。mid 保证顺序和去重；opt 取值 insert、update、delete。

                ## 存储与查询

                实时数据写入 HDFS 的 RTF 文件，历史与实时数据由 RTFReader 合并；Hive 外部表必须使用 com.jd.dw.RTFInputFormat。
                """;
        int updated = jdbc.update(
                "UPDATE kb_document SET title=?, content=?, updated_at=NOW() WHERE doc_id=?",
                "RTF实时数据湖接入规范（2026-07修订）", content, "rtf-intro");
        // 运维手册里也写了保留天数，一并改掉，避免回答出现 3 天/7 天冲突
        updated += jdbc.update(
                "UPDATE kb_document SET content=REPLACE(content, '3 天', '7 天'), updated_at=NOW() WHERE doc_id='rtf-ops'");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("docId", "rtf-intro");
        result.put("updated", updated);
        result.put("hint", "已写入 RTF 源库，等待 binlog 监听器同步");
        return result;
    }

    public Map<String, Object> syncKnowledge() {        List<Map<String, Object>> rows;
        try {
            rows = jdbc.queryForList("SELECT * FROM kb_document");
        } catch (Exception e) {
            throw ApiException.unavailable("读取 RTF 源库 kb_document 失败: " + e.getMessage());
        }
        int synced = 0;
        int skipped = 0;
        int failed = 0;
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            try {
                String content = text(row.get("content"));
                if (content.isBlank()) {
                    skipped++;
                    continue;
                }
                ingestService.importDocument(new IngestService.DocInput(
                        text(row.get("doc_id")),
                        text(row.get("title")),
                        content,
                        text(row.get("domain")),
                        text(row.get("security_level")),
                        "rtf-sync",
                        "rtf:test.kb_document",
                        text(row.get("effective_date"))));
                synced++;
            } catch (Exception e) {
                failed++;
                errors.add(text(row.get("doc_id")) + ": " + e.getMessage());
                log.warn("sync RTF kb_document failed: {}", e.getMessage());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sourceTable", "kb_document");
        result.put("total", rows.size());
        result.put("synced", synced);
        result.put("skipped", skipped);
        result.put("failed", failed);
        result.put("errors", errors);
        return result;
    }

    private List<String> tableNames() {
        List<Map<String, Object>> rows = jdbc.queryForList("SHOW TABLES");
        List<String> names = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            row.values().stream().findFirst().ifPresent(v -> names.add(String.valueOf(v)));
        }
        return names;
    }

    private long count(String table) {
        try {
            Long value = jdbc.queryForObject("SELECT COUNT(*) FROM `" + safeTable(table) + "`", Long.class);
            return value == null ? 0 : value;
        } catch (Exception e) {
            return 0;
        }
    }

    private List<String> columns(String table) {
        List<String> columns = new ArrayList<>();
        for (Map<String, Object> row : jdbc.queryForList("SHOW COLUMNS FROM `" + safeTable(table) + "`")) {
            Object field = row.get("Field");
            if (field != null) {
                columns.add(String.valueOf(field));
            }
        }
        return columns;
    }

    private String safeTable(String table) {
        if (table == null || !table.matches("[A-Za-z0-9_]+")) {
            throw ApiException.badRequest("非法表名");
        }
        if (!tableNames().contains(table)) {
            throw ApiException.notFound("RTF 源库中不存在表: " + table);
        }
        return table;
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
