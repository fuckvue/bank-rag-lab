package com.bank.rag.rtf;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rtf")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.rtf", name = "enabled", havingValue = "true")
public class RtfController {

    private final RtfSourceService sourceService;
    private final RtfEventService eventService;
    private final ObjectProvider<RtfBinlogListener> binlogListener;

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>(sourceService.status());
        RtfBinlogListener listener = binlogListener.getIfAvailable();
        result.put("binlog", listener == null ? Map.of("enabled", false) : listener.status());
        return result;
    }

    @GetMapping("/tables")
    public List<Map<String, Object>> tables() {
        return sourceService.tables();
    }

    @GetMapping("/preview")
    public Map<String, Object> preview(@RequestParam String table,
                                       @RequestParam(defaultValue = "20") int limit) {
        return sourceService.preview(table, limit);
    }

    @PostMapping("/sync-kb")
    public Map<String, Object> syncKnowledge() {
        return sourceService.syncKnowledge();
    }

    @PostMapping("/demo-update")
    public Map<String, Object> demoUpdate() {
        return sourceService.demoUpdate();
    }

    @PostMapping("/events")
    public Map<String, Object> applyEvent(@RequestBody RtfEvent event) {
        return eventService.apply(event);
    }

    @GetMapping("/events/recent")
    public List<Map<String, Object>> recentEvents() {
        return eventService.recent();
    }
}
