package com.bank.rag.admin;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import com.bank.rag.config.AppProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class DataQualityService {

    private final AppProperties props;
    private final ObjectMapper objectMapper;

    public Map<String, Object> report() {
        try {
            Path path = Path.of(props.getDqPath());
            if (!Files.exists(path)) {
                return Map.of("available", false,
                        "message", "未找到数据质量报告，请先运行 etl/clean_pipeline.py");
            }
            String json = Files.readString(path, StandardCharsets.UTF_8);
            Map<String, Object> data = objectMapper.readValue(json, new TypeReference<>() {
            });
            Map<String, Object> result = new LinkedHashMap<>(data);
            result.put("available", true);
            return result;
        } catch (Exception e) {
            log.warn("read data quality report failed: {}", e.getMessage());
            return Map.of("available", false, "message", "读取报告失败: " + e.getMessage());
        }
    }
}
