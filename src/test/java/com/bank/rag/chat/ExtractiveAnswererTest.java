package com.bank.rag.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.bank.rag.retrieve.EsHit;
import com.bank.rag.retrieve.RankedHit;
import org.junit.jupiter.api.Test;

class ExtractiveAnswererTest {

    private final ExtractiveAnswerer answerer = new ExtractiveAnswerer();

    @Test
    void shouldCiteSourceSentence() {
        EsHit hit = new EsHit("doc-0", "mortgage", "个人住房贷款管理办法", "第三章 首付比例",
                "首套住房商业性个人住房贷款最低首付款比例为20%。二套住房最低首付款比例为30%。",
                "零售信贷", "内部", "零售信贷部", "2026-01-01", 0, 1.0);
        String answer = answerer.answer("首套房首付比例是多少？",
                List.of(new RankedHit(hit, 1.0, 1.0, 1, 1)),
                List.of("首套", "首付", "比例"));
        assertThat(answer).contains("20%");
        assertThat(answer).contains("[1]");
        assertThat(answer).contains("个人住房贷款管理办法");
    }

    @Test
    void shouldRefuseWhenNoHits() {
        String answer = answerer.answer("不存在的制度", List.of(), List.of());
        assertThat(answer).contains("未找到");
    }
}
