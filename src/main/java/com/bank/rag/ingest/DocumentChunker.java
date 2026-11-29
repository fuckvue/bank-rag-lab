package com.bank.rag.ingest;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * 面向中文制度文档的切片器：
 * 1. 先按标题/章节切“节”，保证语义边界；
 * 2. 节内按句子打包，超过 maxChars 才切；
 * 3. 相邻切片保留 overlapChars 的句子重叠，降低“答案被切断”的概率。
 */
@Component
public class DocumentChunker {

    private static final int MAX_CHARS = 450;
    private static final int OVERLAP_CHARS = 70;
    private static final Pattern CHAPTER = Pattern.compile("^第[一二三四五六七八九十百]+[章节].*");
    private static final Pattern CN_SECTION = Pattern.compile("^[一二三四五六七八九十]+、.{2,30}$");
    private static final Pattern CN_SUB = Pattern.compile("^（[一二三四五六七八九十]+）.{2,30}$");

    public List<Chunk> chunk(String docId, String title, String content) {
        List<Section> sections = splitSections(content);
        List<Chunk> chunks = new ArrayList<>();
        int index = 0;
        for (Section section : sections) {
            List<String> sentences = splitSentences(section.body());
            List<String> buffer = new ArrayList<>();
            int length = 0;
            for (String sentence : sentences) {
                if (length > 0 && length + sentence.length() > MAX_CHARS) {
                    chunks.add(build(docId, title, section.heading(), buffer, index++));
                    List<String> carry = overlap(buffer);
                    buffer = new ArrayList<>(carry);
                    length = carry.stream().mapToInt(String::length).sum();
                }
                buffer.add(sentence);
                length += sentence.length();
            }
            if (!buffer.isEmpty()) {
                chunks.add(build(docId, title, section.heading(), buffer, index++));
            }
        }
        return chunks;
    }

    private Chunk build(String docId, String title, String heading, List<String> sentences, int index) {
        String text = String.join("", sentences)
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{2,}", "\n")
                .trim();
        return new Chunk(docId + "-" + index, docId, title, heading, text, index);
    }

    private List<String> overlap(List<String> buffer) {
        List<String> carry = new ArrayList<>();
        int total = 0;
        for (int i = buffer.size() - 1; i >= 0 && total < OVERLAP_CHARS; i--) {
            String s = buffer.get(i);
            carry.add(0, s);
            total += s.length();
        }
        if (carry.size() == buffer.size()) {
            return List.of();
        }
        return carry;
    }

    private List<Section> splitSections(String content) {
        List<Section> sections = new ArrayList<>();
        if (content == null || content.isBlank()) {
            return sections;
        }
        String currentHeading = "";
        StringBuilder body = new StringBuilder();
        for (String rawLine : content.replace("\r\n", "\n").replace("\r", "\n").split("\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (isHeading(line)) {
                flush(sections, currentHeading, body);
                currentHeading = cleanHeading(line);
            } else {
                body.append(line).append('\n');
            }
        }
        flush(sections, currentHeading, body);
        return sections;
    }

    private void flush(List<Section> sections, String heading, StringBuilder body) {
        String text = body.toString().trim();
        if (!text.isEmpty()) {
            sections.add(new Section(heading, text));
        }
        body.setLength(0);
    }

    private boolean isHeading(String line) {
        if (line.startsWith("#")) {
            return true;
        }
        return CHAPTER.matcher(line).matches()
                || CN_SECTION.matcher(line).matches()
                || CN_SUB.matcher(line).matches();
    }

    private String cleanHeading(String line) {
        return line.replaceFirst("^#+\\s*", "").replaceAll("[：:]$", "").trim();
    }

    private List<String> splitSentences(String text) {
        String normalized = text.replaceAll("[ \\t]+", " ")
                .replaceAll("\\n+", "\n")
                .trim();
        List<String> result = new ArrayList<>();
        for (String paragraph : normalized.split("\n")) {
            if (paragraph.isBlank()) {
                continue;
            }
            String[] parts = paragraph.split("(?<=[。！？；])");
            for (String part : parts) {
                String p = part.trim();
                if (!p.isEmpty()) {
                    result.add(p);
                }
            }
        }
        return result;
    }

    private record Section(String heading, String body) {
    }
}
