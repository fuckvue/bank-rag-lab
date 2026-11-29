# RTF 数据湖集成说明

> 目标：把 `rtf-lake` 已有的 **MySQL binlog 源库**、**RtfData 消息契约**、**RTF 表查询方式** 接到 `bank-rag-lab`，形成“数据中台 / 实时数据湖 → AI 应用”的完整链路。

---

## 1. rtf-lake 到底有哪些“接口”和“数据库”？

先澄清一个容易误解的点：**rtf-lake 本身没有 REST Controller**。它是京东开源的实时数据湖，接口是“数据接口”，不是 HTTP 接口：

| 类型 | 具体东西 | 说明 |
| --- | --- | --- |
| 数据源 | MySQL binlog | `rtf-writer-local` 用 `BinaryLogClient` 监听 `binlog.properties` 里的 `DT_names` |
| 消息契约 | `RtfData` Avro | `mid/db/tb/ts/opt/src/cur` 七个字段，见 `rtf-data-collect/.../avro/RtfData.java` |
| 消息通道 | Kafka topics | `tpUsermessage`、`tpStudentscore`，见 `spark_rtf.properties` / `spark_rtf2.properties` |
| 存储 | HDFS RTF 文件 | 历史数据 + 实时数据，按主键 hash 分片 |
| 查询接口 | `RTFInputFormat` | Hive/Spark/Presto 外部表通过它读取，合并历史与实时 |
| 示例库表 | `test.test_usermessage(id,name,age)`、`test.test_studentscore(id,name,score)` | 来自 `binlog.properties` 和 `spark_rtf*.properties` |

所以集成点有三个：

1. **读源库**：直接 JDBC 读 RTF 的 MySQL 源库；
2. **消费变更**：用与 RTF 相同的 binlog 协议，把 `RtfData` 应用到 RAG；
3. **接消息契约**：提供 HTTP 接口接收 `RtfData`，未来可把 Kafka 消费者接进来。

---

## 2. 集成后的架构

```mermaid
flowchart LR
    subgraph RTF["rtf-lake（已有）"]
        M[(MySQL 源库<br/>test.test_usermessage<br/>test.test_studentscore<br/>test.kb_document)]
        B["binlog（ROW）"]
        K["Kafka topics<br/>tpUsermessage / tpStudentscore"]
        H["HDFS RTF 文件"]
        R["RTFInputFormat<br/>Hive/Spark/Presto"]
        M --> B
        M --> K
        K --> H
        H --> R
    end

    subgraph APP["bank-rag-lab（新增）"]
        L["RtfBinlogListener<br/>同一套 RtfData 契约"]
        S["RtfSourceService<br/>JDBC 读源库"]
        E["RtfEventService<br/>insert/update/delete"]
        I["IngestService<br/>切片 + 向量 + ES"]
        Q["RAG 问答 / 评测"]
        L --> E
        S --> I
        E --> I
        I --> Q
    end

    B -. binlog 实时 .-> L
    M -. JDBC 批量 .-> S
    R -. 批量/离线（扩展） .-> S
```

---

## 3. 新增的模块

| 类 | 作用 |
| --- | --- |
| `RtfJdbcProvider` | 独立 Hikari 连接池，连 RTF 源库；不暴露 `DataSource` Bean，避免 JPA 误用 |
| `RtfSourceService` | `SHOW TABLES`、表预览、`kb_document` 批量同步、演示更新 |
| `RtfBinlogListener` | 监听 RTF 源库 binlog：TABLE_MAP + WRITE/UPDATE/DELETE ROWS → `RtfEvent` |
| `RtfEventService` | 事件落库 `rtf_event_log`；`kb_document` 事件应用到 `IngestService` |
| `RtfEvent` | 与 `RtfData` 对齐的 JSON 契约 |
| `RtfController` | `/api/rtf/*` 接口 |
| `RtfDemoSeeder` | 演示用种子文档（JDBC 写入，避免 init SQL 字符集问题） |
| `rtf-mysql` 容器 | 按 RTF 源库结构复刻的 MySQL：`test` 库、binlog ROW、复制账号 |

### API

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/rtf/status` | 源库连接、表数、binlog 运行状态 |
| GET | `/api/rtf/tables` | 源表 + 行数 + 字段 |
| GET | `/api/rtf/preview?table=kb_document&limit=20` | 表数据预览 |
| POST | `/api/rtf/sync-kb` | 把 `test.kb_document` 批量同步到 RAG |
| POST | `/api/rtf/demo-update` | 改源库 `kb_document`，触发 binlog 同步（演示） |
| POST | `/api/rtf/events` | 接收外部 `RtfData` 事件（Kafka 适配位） |
| GET | `/api/rtf/events/recent` | 最近 20 条事件 |

---

## 4. 三条链路

### 4.1 批量：源库 → 知识库

```powershell
curl.exe -X POST http://127.0.0.1:8090/api/rtf/sync-kb
```

`RtfSourceService` 读 `test.kb_document`，逐行调用 `IngestService.importDocument`：

- `doc_id` 作为主键；
- `title/domain/security_level/effective_date/source/content` 映射到知识库；
- checksum 相同则跳过，不同则重建切片与索引；
- 返回 `synced/skipped/failed`。

### 4.2 实时：binlog → 知识库

```text
UPDATE test.kb_document
  → MySQL binlog（ROW）
  → RtfBinlogListener（TABLE_MAP / UPDATE_ROWS）
  → RtfEvent(mid, db=test, tb=kb_document, opt=update, cur={...})
  → RtfEventService.apply
  → IngestService.importDocument
  → Elasticsearch 切片更新
  → /api/chat 立刻能查到新内容
```

演示：

```powershell
curl.exe -X POST http://127.0.0.1:8090/api/rtf/demo-update
# 等 1–3 秒
curl.exe -X POST http://127.0.0.1:8090/api/chat `
  -H "Content-Type: application/json" `
  --data-binary '{\"question\":\"RTF 实时数据默认保留几天？\",\"sessionId\":\"rtf\"}'
```

预期：回答从“3 天”变成“7 天”。

### 4.3 契约：外部 `RtfData` → 知识库

如果 RTF 是 Kafka 版，可以在 Kafka 消费者里把消息转成：

```json
{
  "mid": 1001,
  "db": "test",
  "tb": "kb_document",
  "ts": 1780000000000,
  "opt": "update",
  "src": null,
  "cur": {
    "doc_id": "rtf-intro",
    "title": "RTF实时数据湖接入规范",
    "content": "...",
    "domain": "数据平台",
    "security_level": "内部",
    "effective_date": "2026-07-01"
  }
}
```

POST 到 `/api/rtf/events`，即可复用同一套 `RtfEventService`。  
未来把 HTTP 换成 `@KafkaListener(topics="tpUsermessage")` 即可，业务代码不变。

---

## 5. 配置

### 5.1 Docker Compose（默认）

```yaml
rtf-mysql:
  image: mysql:8.0
  command:
    - --log-bin=mysql-bin
    - --binlog-format=ROW
    - --server-id=1
```

应用环境变量：

```yaml
RTF_ENABLED: "true"
RTF_DB_URL: jdbc:mysql://rtf-mysql:3306/test?...
RTF_DB_USER: rtfuser
RTF_DB_PASSWORD: rtfuser
RTF_BINLOG_ENABLED: "true"
RTF_SEED_DEMO: "true"
RTF_SERVER_ID: "12345"
```

### 5.2 接真实 RTF 集群

把 `RTF_DB_URL` 指向真实 MySQL：

```dotenv
RTF_ENABLED=true
RTF_DB_URL=jdbc:mysql://<rtf-mysql-host>:3306/test?...
RTF_DB_USER=rtfuser
RTF_DB_PASSWORD=******
RTF_BINLOG_ENABLED=true
RTF_SEED_DEMO=false
```

要求：

- MySQL 已开启 `log-bin`、`binlog-format=ROW`；
- 账号有 `SELECT, REPLICATION SLAVE, REPLICATION CLIENT`；
- `RTF_SERVER_ID` 与集群内其他 slave 不冲突；
- 源表结构里有 `kb_document`，或修改 `RtfEventService.KB_TABLE` 指向你的知识表。

> 真实 RTF 的 `test_usermessage` / `test_studentscore` 只用于演示“源表变更被记录”，不会进入 RAG；只有 `kb_document` 会进入知识库。

---

## 6. 与 RTF 原链路的对应关系

| RTF 原组件 | 本项目对应 | 差异 |
| --- | --- | --- |
| `rtf-data-collect` 的 `BinaryLogClient` | `RtfBinlogListener` | 同样监听 binlog；RTF 写 `RealTimeBuffer`，我们写 `RtfEventService` |
| `RtfData` Avro | `RtfEvent` record | 字段一一对应 |
| `rtf-writer-local` 写 HDFS | `IngestService` 写 ES | Sink 不同，契约相同 |
| `rtf-writer-spark-kafka` 消费 Kafka | `/api/rtf/events` | 当前是 HTTP 契约，未来换 `@KafkaListener` |
| `RTFInputFormat` 读 HDFS | 未实现 | 需要 Hadoop/HDFS 环境；生产可用它做批量回灌 |
| Hive 外表 | 未实现 | 可用 Presto/Spark 查 RTF 表后导出 JSONL，再走 `/api/rtf/sync-kb` |

---

## 7. 为什么不在本项目里跑完整 RTF？

完整 RTF 需要：

- Hadoop/HDFS（2.x/3.x）；
- Spark 2.4 + Scala 2.11；
- Kafka + ZooKeeper（Kafka 版）；
- JDK 8；
- 至少一台 Linux 集群/多节点。

这台 Windows 笔记本上跑不动，也没必要：**我们复现的是“契约 + 链路 + 数据流”，不是集群本身**。  
面试时这样讲：

> “我没有在本地起 Hadoop/Spark 集群，而是用同一套 binlog 协议和 RtfData 契约，把 RTF 的变更接到 RAG。生产环境把源库地址换成真实 MySQL，或把 HTTP 事件换成 Kafka 消费者即可，业务侧代码不变。”

---

## 8. 排错

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| `/api/rtf/status` 404 | `RTF_ENABLED=false` | compose 设 `RTF_ENABLED=true` |
| `connected=false` | rtf-mysql 未启动/账号错 | `docker compose ps`、看 `RTF_DB_URL` |
| `binlog.running=false` | 权限不足/binlog 未开/server-id 冲突 | 检查 `SHOW GRANTS`、`SHOW VARIABLES LIKE 'log_bin'` |
| 事件不出现 | binlog listener 未连上 | 看应用日志 `RTF binlog listener connecting` |
| 中文乱码 | 源库字符集/客户端连接字符集 | 源库 `utf8mb4`；本项目用 JDBC 写入种子，避免 init SQL 问题 |
| 同步后问答没变化 | Redis 缓存 | `docker exec bankrag-redis redis-cli FLUSHDB` 或等 10 分钟 |

---

## 9. 安全与边界

- `rtfuser` 只有 `SELECT + REPLICATION`，不能写源库；
- `RTF_SEED_DEMO=true` 仅用于演示，会写 `kb_document`；生产必须 `false`；
- 演示用的 `rtf-mysql` 是本地容器，不是真实 RTF 集群；
- 真实银行环境还要加：网络隔离、TLS、审计、字段级权限、脱敏网关。

---

## 10. 一句话总结

> `rtf-lake` 负责“把 MySQL 变更可靠地变成实时数据”，`bank-rag-lab` 负责“把制度/知识变成可问答、可评测的 AI 应用”。两者通过 **MySQL 源库 + `RtfData` 契约 + binlog** 串起来，既不重复造数据湖，也不让 AI 应用悬空。
