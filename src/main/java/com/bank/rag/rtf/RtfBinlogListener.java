package com.bank.rag.rtf;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.bank.rag.config.AppProperties;
import com.github.shyiko.mysql.binlog.BinaryLogClient;
import com.github.shyiko.mysql.binlog.event.DeleteRowsEventData;
import com.github.shyiko.mysql.binlog.event.Event;
import com.github.shyiko.mysql.binlog.event.EventType;
import com.github.shyiko.mysql.binlog.event.TableMapEventData;
import com.github.shyiko.mysql.binlog.event.UpdateRowsEventData;
import com.github.shyiko.mysql.binlog.event.WriteRowsEventData;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
/**
 * 直接用 MySQL binlog 消费 rtf-lake 源库的变更。
 *
 * 这就是 rtf-writer-local 的“采集端”逻辑：TABLE_MAP + WRITE/UPDATE/DELETE ROWS
 * → RtfData(mid,db,tb,ts,opt,src,cur)。区别只是 RTF 写 HDFS，我们写 RAG 知识库。
 *
 * 需要 MySQL 开启 log-bin + binlog-format=ROW，并给 rtfuser 授予
 * REPLICATION SLAVE / REPLICATION CLIENT 权限。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.rtf", name = "binlog-enabled", havingValue = "true")
public class RtfBinlogListener {

    private final AppProperties props;
    private final RtfEventService eventService;
    private final JdbcTemplate jdbc;

    private final Map<Long, TableRef> tableMap = new ConcurrentHashMap<>();
    private final Map<String, List<String>> columnsCache = new ConcurrentHashMap<>();
    private final AtomicLong mid = new AtomicLong(System.currentTimeMillis() * 1000);
    private final AtomicLong eventCount = new AtomicLong();

    private volatile BinaryLogClient client;
    private volatile Thread thread;
    private volatile boolean connected;
    private volatile String lastError;
    private volatile LocalDateTime lastEventAt;

    public RtfBinlogListener(AppProperties props, RtfEventService eventService, RtfJdbcProvider jdbcProvider) {
        this.props = props;
        this.eventService = eventService;
        this.jdbc = jdbcProvider.jdbc();
    }

    @PostConstruct
    public void start() {
        String[] hostPort = parseHostPort(props.getRtf().getUrl());
        String host = hostPort[0];
        int port = Integer.parseInt(hostPort[1]);
        client = new BinaryLogClient(host, port, props.getRtf().getUsername(), props.getRtf().getPassword());
        client.setServerId(props.getRtf().getServerId());
        client.registerEventListener(this::onEvent);
        thread = new Thread(() -> {
            try {
                log.info("RTF binlog listener connecting to {}:{}", host, port);
                client.connect();
            } catch (Exception e) {
                lastError = e.getMessage();
                log.warn("RTF binlog listener stopped: {}", e.getMessage());
            }
        }, "rtf-binlog-listener");
        thread.setDaemon(true);
        thread.start();
    }

    @PreDestroy
    public void stop() {
        try {
            if (client != null) {
                client.disconnect();
            }
        } catch (Exception ignored) {
        }
    }

    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", true);
        result.put("running", thread != null && thread.isAlive());
        result.put("events", eventCount.get());
        result.put("lastEventAt", lastEventAt);
        result.put("lastError", lastError);
        result.put("tableMap", tableMap.values().stream().map(TableRef::toString).toList());
        return result;
    }

    private void onEvent(Event event) {
        if (event == null) {
            return;
        }
        EventType type = event.getHeader().getEventType();
        try {
            if (type == EventType.TABLE_MAP) {
                TableMapEventData data = event.getData();
                tableMap.put(data.getTableId(), new TableRef(data.getDatabase(), data.getTable()));
                return;
            }
            if (EventType.isWrite(type)) {
                WriteRowsEventData data = event.getData();
                TableRef ref = tableMap.get(data.getTableId());
                for (Serializable[] row : data.getRows()) {
                    emit(ref, "insert", null, row);
                }
            } else if (EventType.isUpdate(type)) {
                UpdateRowsEventData data = event.getData();
                TableRef ref = tableMap.get(data.getTableId());
                for (Map.Entry<Serializable[], Serializable[]> row : data.getRows()) {
                    emit(ref, "update", row.getKey(), row.getValue());
                }
            } else if (EventType.isDelete(type)) {
                DeleteRowsEventData data = event.getData();
                TableRef ref = tableMap.get(data.getTableId());
                for (Serializable[] row : data.getRows()) {
                    emit(ref, "delete", row, null);
                }
            }
        } catch (Exception e) {
            lastError = e.getMessage();
            log.warn("process binlog event failed: {}", e.getMessage());
        }
    }

    private void emit(TableRef ref, String opt, Serializable[] before, Serializable[] after) {
        if (ref == null) {
            return;
        }
        List<String> columns = columns(ref.db(), ref.table());
        Map<String, Object> src = before == null ? null : toMap(columns, before);
        Map<String, Object> cur = after == null ? null : toMap(columns, after);
        RtfEvent event = new RtfEvent(
                mid.incrementAndGet(),
                ref.db(),
                ref.table(),
                System.currentTimeMillis(),
                opt,
                src,
                cur);
        eventCount.incrementAndGet();
        lastEventAt = LocalDateTime.now();
        eventService.apply(event);
        log.info("RTF binlog {} {}.{} applied={}", opt, ref.db(), ref.table(), event.tb());
    }

    private Map<String, Object> toMap(List<String> columns, Serializable[] row) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < columns.size() && i < row.length; i++) {
            Object value = row[i];
            if (value instanceof byte[] bytes) {
                value = new String(bytes, StandardCharsets.UTF_8);
            }
            map.put(columns.get(i), value);
        }
        return map;
    }

    private List<String> columns(String db, String table) {
        String key = db + "." + table;
        return columnsCache.computeIfAbsent(key, k -> {
            try {
                return jdbc.queryForList(
                        "SELECT COLUMN_NAME FROM information_schema.COLUMNS " +
                                "WHERE TABLE_SCHEMA=? AND TABLE_NAME=? ORDER BY ORDINAL_POSITION",
                        String.class, db, table);
            } catch (Exception e) {
                log.warn("load columns failed for {}: {}", key, e.getMessage());
                return new ArrayList<>();
            }
        });
    }

    private String[] parseHostPort(String jdbcUrl) {
        String prefix = "jdbc:mysql://";
        String rest = jdbcUrl.startsWith(prefix) ? jdbcUrl.substring(prefix.length()) : jdbcUrl;
        int slash = rest.indexOf('/');
        String hostPort = slash >= 0 ? rest.substring(0, slash) : rest;
        String[] parts = hostPort.split(":");
        return new String[]{parts[0], parts.length > 1 ? parts[1] : "3306"};
    }

    private record TableRef(String db, String table) {
    }
}
