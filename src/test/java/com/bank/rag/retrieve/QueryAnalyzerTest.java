package com.bank.rag.retrieve;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class QueryAnalyzerTest {

    private final QueryAnalyzer analyzer = new QueryAnalyzer();

    @Test
    void shouldExpandMortgageSynonyms() {
        String expanded = analyzer.expand("房贷提前还款要违约金吗？");
        assertThat(expanded).contains("个人住房贷款");
        assertThat(expanded).contains("违约金");
        assertThat(analyzer.detectDomain("房贷提前还款")).isEqualTo("零售信贷");
    }

    @Test
    void shouldExtractTerms() {
        List<String> terms = analyzer.terms("信用卡免息期多少天？");
        assertThat(terms).contains("信用卡");
        assertThat(terms).contains("免息");
    }
}
