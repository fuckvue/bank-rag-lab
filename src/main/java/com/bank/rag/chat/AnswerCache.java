package com.bank.rag.chat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 问答结果缓存：相同问题在 TTL 内直接复用，降低模型/检索成本。
 * Redis 不可用时自动跳过缓存，不影响主流程。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnswerCache {

    private static final Duration TTL = Duration.ofMinutes(10);

    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final ObjectMapper objectMapper;

    public String key(String question, int topK) {
        String normalized = question.replaceAll("\\s+", "").toLowerCase();
        return "bankrag:answer:" + sha256(normalized + "|" + topK).substring(0, 20);
    }

    public Optional<CachedAnswer> get(String key) {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return Optional.empty();
        }
        try {
            String json = redis.opsForValue().get(key);
            if (json == null || json.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json, CachedAnswer.class));
        } catch (Exception e) {
            log.debug("cache get failed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    public void put(String key, CachedAnswer value) {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        try {
            redis.opsForValue().set(key, objectMapper.writeValueAsString(value), TTL);
        } catch (Exception e) {
            log.debug("cache put failed: {}", e.getMessage());
        }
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
