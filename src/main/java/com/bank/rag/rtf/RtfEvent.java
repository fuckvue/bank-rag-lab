package com.bank.rag.rtf;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 与 rtf-lake 的 Avro RtfData 对齐的消息契约：
 * mid/db/tb/ts/opt/src/cur。
 * 单机版 RTF 从 MySQL binlog 解析后写入 HDFS；这里把同一份契约接到 RAG。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RtfEvent(
        long mid,
        String db,
        String tb,
        long ts,
        String opt,
        Map<String, Object> src,
        Map<String, Object> cur) {
}
