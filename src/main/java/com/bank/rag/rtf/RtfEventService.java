package com.bank.rag.rtf;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.bank.rag.common.ApiException;
import com.bank.rag.ingest.IngestService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

/**
 * 把 RTF 的 RtfData 事件应用到 RAG 知识库。
 *
 * 当前支持 knowledge table：kb_document（insert/update/delete）。
 * 其他表（test_usermessage / test_studentscore）只记录事件，便于演示 RTF 源表变更。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RtfEventService {

    public static final String KB_TABLE = "kb_document";

    private final RtfEventLogRepository repository;
    private final IngestService ingestService;
    private final ObjectMapper objectMapper;

    public Map<String, Object> apply(RtfEvent event) {
        validate(event);
        if (event.mid() > 0 && repository.existsByMidAndDbNameAndTableName(event.mid(), event.db(), event.tb())) {
            return Map.of("applied", false, "duplicate", true, "message", "重复的 mid，已忽略");
        }
        RtfEventLog eventLog = new RtfEventLog();
        eventLog.setMid(event.mid());
        eventLog.setDbName(event.db());
        eventLog.setTableName(event.tb());
        eventLog.setTs(event.ts());
        eventLog.setOpt(event.opt());
        eventLog.setReceivedAt(LocalDateTime.now());
        try {
            eventLog.setSrcJson(objectMapper.writeValueAsString(event.src() == null ? Map.of() : event.src()));
            eventLog.setCurJson(objectMapper.writeValueAsString(event.cur() == null ? Map.of() : event.cur()));
        } catch (Exception e) {
            eventLog.setSrcJson("{}");
            eventLog.setCurJson("{}");
        }
        eventLog = repository.save(eventLog);

        String message = "非知识库表，事件已记录";
        boolean applied = false;
        try {
            if (KB_TABLE.equals(event.tb())) {
                applyKnowledge(event);
                applied = true;
                message = "已同步到知识库";
            }
        } catch (Exception e) {
            message = "应用失败: " + e.getMessage();
            log.error("apply RTF event failed", e);
        }
        eventLog.setApplied(applied);
        eventLog.setMessage(message);
        repository.save(eventLog);
        return Map.of(
                "applied", applied,
                "eventId", eventLog.getId(),
                "tb", event.tb(),
                "opt", event.opt(),
                "message", message);
    }

    public List<Map<String, Object>> recent() {
        return repository.findTop20ByOrderByReceivedAtDesc().stream().map(eventLog -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", eventLog.getId());
            item.put("mid", eventLog.getMid());
            item.put("db", eventLog.getDbName());
            item.put("tb", eventLog.getTableName());
            item.put("opt", eventLog.getOpt());
            item.put("applied", eventLog.isApplied());
            item.put("message", eventLog.getMessage());
            item.put("receivedAt", eventLog.getReceivedAt());
            return item;
        }).toList();
    }

    private void applyKnowledge(RtfEvent event) {
        Map<String, Object> data = "delete".equalsIgnoreCase(event.opt()) ? event.src() : event.cur();
        if (data == null || data.isEmpty()) {
            throw ApiException.badRequest("事件缺少 src/cur 数据");
        }
        String docId = text(data.get("doc_id"));
        if (docId.isBlank()) {
            throw ApiException.badRequest("kb_document 事件缺少 doc_id");
        }
        if ("delete".equalsIgnoreCase(event.opt())) {
            ingestService.delete(docId);
            return;
        }
        String content = text(data.get("content"));
        if (content.isBlank()) {
            throw ApiException.badRequest("kb_document 事件缺少 content");
        }
        ingestService.importDocument(new IngestService.DocInput(
                docId,
                text(data.get("title")),
                content,
                text(data.get("domain")),
                text(data.get("security_level")),
                "rtf-cdc",
                event.db() + "." + event.tb(),
                text(data.get("effective_date"))));
    }

    private void validate(RtfEvent event) {
        if (event == null || event.db() == null || event.db().isBlank()) {
            throw ApiException.badRequest("RTF 事件缺少 db");
        }
        if (event.tb() == null || event.tb().isBlank()) {
            throw ApiException.badRequest("RTF 事件缺少 tb");
        }
        if (event.opt() == null || !List.of("insert", "update", "delete").contains(event.opt().toLowerCase())) {
            throw ApiException.badRequest("opt 只能是 insert/update/delete");
        }
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
