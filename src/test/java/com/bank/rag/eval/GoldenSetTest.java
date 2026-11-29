package com.bank.rag.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class GoldenSetTest {

    @Test
    void shouldLoadThirtyValidCases() throws Exception {
        ClassPathResource resource = new ClassPathResource("eval/golden-set.jsonl");
        String text = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        ObjectMapper mapper = new ObjectMapper();
        List<GoldenCase> cases = text.lines()
                .filter(line -> !line.isBlank())
                .map(line -> {
                    try {
                        return mapper.readValue(line, GoldenCase.class);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                })
                .toList();

        assertThat(cases).hasSize(30);
        assertThat(cases).extracting(GoldenCase::id).doesNotHaveDuplicates();
        assertThat(cases).allMatch(c -> c.question() != null && !c.question().isBlank());
        assertThat(cases).allMatch(c -> c.expectedDocIds() != null && !c.expectedDocIds().isEmpty());
        assertThat(cases).allMatch(c -> c.keywords() != null && !c.keywords().isEmpty());

        // 期望的 doc_id 必须来自现有种子文档
        var allowed = new HashSet<>(List.of(
                "mortgage", "credit-card", "wealth", "aml", "mobile-bank",
                "credit-report", "data-security", "deposit-insurance", "sme-loan", "faq"));
        assertThat(cases).allMatch(c -> allowed.containsAll(c.expectedDocIds()));
    }
}
