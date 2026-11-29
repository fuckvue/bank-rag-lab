package com.bank.rag.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class DocumentChunkerTest {

    private final DocumentChunker chunker = new DocumentChunker();

    @Test
    void shouldSplitByHeadingAndKeepChunkIdsUnique() {
        String content = """
                # 测试办法

                ## 第一章 总则

                为规范业务，制定本办法。本办法适用于个人客户。

                ## 第二章 额度

                首套住房最低首付款比例为20%。二套住房最低首付款比例为30%。
                贷款期限最长不超过30年。提前还款最低金额为1万元。
                """;
        List<Chunk> chunks = chunker.chunk("doc1", "测试办法", content);
        assertThat(chunks).isNotEmpty();
        assertThat(chunks).extracting(Chunk::chunkId).doesNotHaveDuplicates();
        assertThat(chunks).allMatch(c -> !c.content().isBlank());
        assertThat(chunks).anyMatch(c -> c.heading().contains("第二章"));
        assertThat(chunks).anyMatch(c -> c.content().contains("20%"));
    }

    @Test
    void shouldNotProduceHugeChunks() {
        StringBuilder sb = new StringBuilder("# 长文\n\n## 章节\n\n");
        for (int i = 0; i < 100; i++) {
            sb.append("这是第").append(i).append("条测试条款，用于验证切片长度不会无限增长。");
        }
        List<Chunk> chunks = chunker.chunk("doc2", "长文", sb.toString());
        assertThat(chunks).isNotEmpty();
        assertThat(chunks).allMatch(c -> c.content().length() <= 700);
    }
}
