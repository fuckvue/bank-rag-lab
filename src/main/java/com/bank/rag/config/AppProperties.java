package com.bank.rag.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Llm llm = new Llm();
    private Es es = new Es();
    private Retrieval retrieval = new Retrieval();
    private Mq mq = new Mq();
    private Rtf rtf = new Rtf();
    private String seedPath = "etl/output/docs.jsonl";
    private String goldenPath = "src/main/resources/eval/golden-set.jsonl";
    private String dqPath = "etl/output/quality_report.json";

    @Data
    public static class Llm {
        private boolean enabled = false;
    }

    @Data
    public static class Es {
        private String url = "http://127.0.0.1:9210";
        private String index = "bank_kb";
    }

    @Data
    public static class Retrieval {
        private int topK = 5;
        private int bm25Size = 30;
        private int knnSize = 30;
        private int rrfK = 60;
    }

    @Data
    public static class Mq {
        private boolean enabled = false;
        private String queue = "kb.reindex";
    }

    @Data
    public static class Rtf {
        private boolean enabled = false;
        private String url = "jdbc:mysql://127.0.0.1:3317/test?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false";
        private String username = "rtfuser";
        private String password = "rtfuser";
        private boolean binlogEnabled = false;
        private boolean seedDemo = false;
        private long serverId = 12345;
    }
}
