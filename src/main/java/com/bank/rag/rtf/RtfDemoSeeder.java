package com.bank.rag.rtf;

import java.util.List;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 演示用 RTF 源库种子：用 JDBC 写入中文知识文档，避免 MySQL init SQL 的字符集问题。
 * 仅当 RTF_SEED_DEMO=true 时启用，生产环境不要打开。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.rtf", name = "seed-demo", havingValue = "true")
public class RtfDemoSeeder implements ApplicationRunner {

    private final RtfJdbcProvider provider;

    @Override
    public void run(ApplicationArguments args) {
        try {
            seed("rtf-intro", "RTF实时数据湖接入规范", "数据平台", "内部", "2026-07-01", "RTF数据平台组", """
                    # RTF实时数据湖接入规范

                    ## 一、接入方式

                    RTF 支持两种数据源：MySQL binlog 和 Kafka。单机版直接监听 MySQL binlog；Kafka 版由采集端把变更写入 topic，再由 Spark 消费写入 HDFS。

                    MySQL 需要开启 log-bin，并将 binlog-format 设置为 ROW，server_id 必须唯一。需要创建复制账号并授予 SELECT、REPLICATION SLAVE、REPLICATION CLIENT 权限。

                    ## 二、消息格式

                    RTF 的每条变更消息包含 mid、db、tb、ts、opt、src、cur 七个字段。mid 是事务内严格递增的消息编号，用于保证顺序和去重；opt 取值 insert、update、delete；insert 时 src 为空，delete 时 cur 为空。

                    ## 三、存储与查询

                    实时数据写入 HDFS 的 RTF 文件，历史数据与实时数据由 RTFReader 合并。Hive 外部表必须使用 com.jd.dw.RTFInputFormat，否则无法正确读取。建表时按主键去重，查询结果直接是最新状态。

                    ## 四、接入检查清单

                    1. MySQL binlog 已开启且为 ROW；2. 复制账号权限正确；3. binlog.properties 中 host、port、DT_names、Topics 配置正确；4. HDFS 目录已初始化；5. Hive 表已 add jar 并指定 RTFInputFormat。
                    """);
            seed("rtf-ops", "RTF实时表运维手册", "数据平台", "内部", "2026-07-01", "RTF数据平台组", """
                    # RTF实时表运维手册

                    ## 一、Kafka 版参数

                    Kafka 版需要配置 brokerlist、topic、group、checkPointDir、fields、primary_key、offset_filename。每个源表对应一个 topic，例如 test_usermessage 对应 tpUsermessage，test_studentscore 对应 tpStudentscore。

                    ## 二、压实参数

                    START_COMPACTION_FACTOR 控制触发压实的文件大小阈值，MUST_COMPACTION_FACTOR 控制强制压实阈值；CORE_POOL_SIZE、MAX_POOL_SIZE 控制写入线程池；MAX_COMPACTION_NUM 控制单次最大压实文件数。参数过大会导致内存不足，过小会导致小文件过多。

                    ## 三、常见故障

                    1. 修改 MySQL 数据但 HDFS 没有写入：检查 binlog 是否开启、账号权限、host/port 是否正确。
                    2. Hive 查询报 ClassNotFoundException: com.jd.dw.RTFInputFormat：需要在 Hive 中 add jar RTFReaderV2。
                    3. RTFWriter 内存不足：减小 compaction_num 或清理 HDFS 历史数据。

                    ## 四、数据保留

                    实时数据默认保留最近 3 天的变更，历史数据由离线表提供。需要调整保留天数时修改 recently_n_days 参数。
                    """);
        } catch (Exception e) {
            log.warn("RTF demo seed skipped: {}", e.getMessage());
        }
    }

    private void seed(String docId, String title, String domain, String security, String effective,
                      String source, String content) {
        List<String> existing = provider.jdbc().queryForList(
                "SELECT content FROM kb_document WHERE doc_id=?", String.class, docId);
        String old = existing.isEmpty() ? null : existing.get(0);
        if (old != null && !old.isBlank() && !old.contains("?") && !old.contains("\uFFFD")) {
            return;
        }
        provider.jdbc().update(
                "REPLACE INTO kb_document (doc_id,title,domain,security_level,effective_date,source,content) VALUES (?,?,?,?,?,?,?)",
                docId, title, domain, security, effective, source, content);
        log.info("RTF demo doc seeded: {}", docId);
    }
}
