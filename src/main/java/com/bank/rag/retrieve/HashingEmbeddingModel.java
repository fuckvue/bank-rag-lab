package com.bank.rag.retrieve;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

/**
 * 零依赖的本地向量化实现：字符/词特征哈希到固定维度。
 *
 * 优点：离线可跑、确定性、无需 API Key。
 * 局限：它是“词法向量”，不是语义向量。生产环境应替换为 bge-m3、
 * text-embedding-3-small 等模型，只需实现 EmbeddingModel 接口。
 */
@Component
public class HashingEmbeddingModel implements EmbeddingModel {

    private static final int DIM = 512;

    @Override
    public float[] embed(String text) {
        float[] vector = new float[DIM];
        if (text == null || text.isBlank()) {
            return vector;
        }
        List<String> tokens = tokenize(text);
        for (String token : tokens) {
            int h = token.hashCode();
            int idx = Math.floorMod(h, DIM);
            float sign = (h & 1) == 0 ? 1.0f : -1.0f;
            vector[idx] += sign;
        }
        normalize(vector);
        return vector;
    }

    private void normalize(float[] vector) {
        double sum = 0;
        for (float v : vector) {
            sum += v * v;
        }
        if (sum == 0) {
            return;
        }
        float norm = (float) Math.sqrt(sum);
        for (int i = 0; i < vector.length; i++) {
            vector[i] /= norm;
        }
    }

    private List<String> tokenize(String text) {
        String s = text.toLowerCase()
                .replaceAll("[\\p{Punct}\\s，。！？；：、“”‘’（）《》【】·…—]+", " ")
                .trim();
        List<String> tokens = new ArrayList<>();
        StringBuilder latin = new StringBuilder();
        StringBuilder cjk = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isCjk(c)) {
                flushLatin(latin, tokens);
                cjk.append(c);
            } else if (Character.isLetterOrDigit(c)) {
                flushCjk(cjk, tokens);
                latin.append(c);
            } else {
                flushLatin(latin, tokens);
                flushCjk(cjk, tokens);
            }
        }
        flushLatin(latin, tokens);
        flushCjk(cjk, tokens);
        return tokens;
    }

    private void flushLatin(StringBuilder sb, List<String> tokens) {
        if (sb.length() > 0) {
            tokens.add(sb.toString());
            sb.setLength(0);
        }
    }

    private void flushCjk(StringBuilder sb, List<String> tokens) {
        if (sb.length() == 0) {
            return;
        }
        String run = sb.toString();
        for (int i = 0; i < run.length(); i++) {
            tokens.add(String.valueOf(run.charAt(i)));
            if (i + 1 < run.length()) {
                tokens.add(run.substring(i, i + 2));
            }
        }
        sb.setLength(0);
    }

    private boolean isCjk(char c) {
        return c >= 0x4E00 && c <= 0x9FFF;
    }

    @Override
    public int dimensions() {
        return DIM;
    }

    @Override
    public String name() {
        return "hash-bigram-512";
    }
}
