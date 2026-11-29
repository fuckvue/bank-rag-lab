package com.bank.rag.chat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.bank.rag.retrieve.RankedHit;
import org.springframework.stereotype.Component;

/**
 * 没有大模型 API Key 时的兜底：从检索到的原文中抽取最相关的句子。
 * 它不是“智能生成”，但可解释、可评测，且不会编造数字。
 */
@Component
public class ExtractiveAnswerer {

    public String answer(String question, List<RankedHit> hits, List<String> terms) {
        if (hits.isEmpty()) {
            return noContext(question);
        }
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < hits.size(); i++) {
            RankedHit hit = hits.get(i);
            for (String sentence : split(hit.hit().content())) {
                if (sentence.length() < 8) {
                    continue;
                }
                candidates.add(new Candidate(sentence, i, score(sentence, hit, terms, question)));
            }
        }
        candidates.sort(Comparator.comparingDouble(Candidate::score).reversed());

        List<Candidate> chosen = new ArrayList<>();
        Set<String> used = new LinkedHashSet<>();
        Map<Integer, Integer> perHit = new HashMap<>();
        for (Candidate c : candidates) {
            if (chosen.size() >= 6) {
                break;
            }
            if (c.score() <= 0 && !chosen.isEmpty()) {
                break;
            }
            if (perHit.getOrDefault(c.hitIndex(), 0) >= 2) {
                continue;
            }
            if (used.add(normalize(c.text()))) {
                chosen.add(c);
                perHit.merge(c.hitIndex(), 1, Integer::sum);
            }
        }
        if (chosen.isEmpty()) {
            return noContext(question);
        }
        // 按来源顺序展示，引用编号与检索结果一致
        chosen.sort(Comparator.comparingInt(Candidate::hitIndex)
                .thenComparing(Comparator.comparingDouble(Candidate::score).reversed()));

        List<String> lines = new ArrayList<>();
        for (Candidate c : chosen) {
            lines.add("- " + trim(c.text(), 160) + " [" + (c.hitIndex() + 1) + "]");
        }
        StringBuilder sb = new StringBuilder("根据知识库中的制度原文，可以确认：\n");
        sb.append(String.join("\n", lines));
        sb.append("\n\n以上内容摘自：");
        for (int i = 0; i < hits.size(); i++) {
            if (i > 0) {
                sb.append("、");
            }
            sb.append(i + 1).append(".《").append(hits.get(i).hit().title()).append("》");
        }
        sb.append("。");
        sb.append("\n\n当前为离线抽取模式（未启用大模型 API），以上为原文片段拼接，不构成业务承诺；具体以最新制度、合同及网点解释为准。");
        return sb.toString();
    }

    public String noContext(String question) {
        return "知识库中未找到与“" + trim(question, 60) + "”直接相关的规定。\n\n"
                + "建议：\n"
                + "1. 换用更具体的业务关键词，例如“首套房首付比例”“信用卡免息期”；\n"
                + "2. 咨询对应业务部门或网点，以最新制度为准；\n"
                + "3. 如涉及具体客户信息，请走授权查询流程，不要在本页面输入身份证号、卡号等敏感信息。";
    }

    private double score(String sentence, RankedHit hit, List<String> terms, String question) {
        double score = 0;
        for (String term : terms) {
            if (term.length() >= 2 && sentence.contains(term)) {
                score += 2.0;
            }
        }
        if (!hit.hit().heading().isBlank() && sentence.contains(hit.hit().heading())) {
            score += 1.5;
        }
        if (!hit.hit().title().isBlank() && sentence.contains(hit.hit().title())) {
            score += 1.0;
        }
        // 理财产品风险等级与投资者类型的对应关系，是高频且容易漏掉的“映射型”知识
        for (Map.Entry<String, String> e : Map.of(
                "R1", "保守型", "R2", "稳健型", "R3", "平衡型",
                "R4", "成长型", "R5", "进取型").entrySet()) {
            if (question.contains(e.getKey()) && sentence.contains(e.getValue())) {
                score += 3.0;
            }
        }
        // 问数量/比例/期限时，优先保留带数字的句子，避免只回答“原则性条款”
        if (sentence.matches(".*\\d+.*")) {
            score += 1.2;
            if (asksQuantity(question)) {
                score += 0.6;
            }
        }
        var matcher = java.util.regex.Pattern.compile("\\d+(?:\\.\\d+)?").matcher(question);
        while (matcher.find()) {
            String number = matcher.group();
            if (!number.isEmpty() && sentence.contains(number)) {
                score += 1.5;
            }
        }
        return score / Math.sqrt(Math.max(8, sentence.length()));
    }

    private boolean asksQuantity(String question) {
        return question.matches(".*(多少|多久|比例|限额|期限|几天|几次|利率|费率|额度|时间|金额|几年|几倍|百分之).*");
    }

    private List<String> split(String content) {
        List<String> result = new ArrayList<>();
        if (content == null) {
            return result;
        }
        for (String paragraph : content.split("\\n+")) {
            for (String part : paragraph.split("(?<=[。！？；])")) {
                String p = part.trim();
                if (p.isEmpty() || p.endsWith("？") || p.endsWith("?")) {
                    continue;
                }
                result.add(p);
            }
        }
        return result;
    }

    private String normalize(String s) {
        return s.replaceAll("\\s+", "").replaceAll("[，。！？；：、]", "");
    }

    private String trim(String s, int max) {
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() <= max ? t : t.substring(0, max) + "…";
    }

    private record Scored(String text, double score) {
    }

    private record Candidate(String text, int hitIndex, double score) {
    }
}
