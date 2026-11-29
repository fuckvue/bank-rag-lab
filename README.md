# 银行 AI 知识助手（bank-rag-lab）

> 一个**能跑起来**的银行 AI 应用工程实践：把“脏数据清洗 → 制度文档切片 → 混合检索 → RAG 回答 → 反馈/评测闭环”串成一条完整链路。
>
> 面向 JD：**AI 应用开发工程师（创新探索）**，尤其适合银行/金融科技岗位的作品集与面试讲解。

![首页](screenshot-chat.png)

| 数据质量 | 评测看板 |
| --- | --- |
| ![数据质量](screenshot-data.png) | ![评测看板](screenshot-eval.png) |

![RTF 数据源](screenshot-rtf.png)

---

## 1. 这个项目解决什么问题？

银行内部有大量制度文档（房贷、信用卡、理财、反洗钱、征信、数据安全……），同时有大量客户/交易数据需要治理。这个项目做两件事：

1. **数据治理**：用 Python + pandas 把“脏”的客户、交易、FAQ 数据清洗成可分析、可脱敏、可审计的数据，并产出质量报告。
2. **RAG 应用**：把清洗后的制度文档切片、建索引，用 **BM25 + 向量混合检索 + RRF 融合 + 轻量重排** 找到依据，再用 **Spring AI** 调用大模型（或离线抽取）生成带引用的答案。
3. **闭环**：点赞/踩落库，30 条 Golden Dataset 自动评测，指标可复现。
4. **接 rtf-lake**：读取 RTF 的 MySQL 源库（`test.test_usermessage` / `test.test_studentscore` / `kb_document`），用 **binlog + RtfData 契约**把知识表变更实时同步到 RAG，形成“数据中台/实时数据湖 → AI 应用”的链路。

所有客户数据、姓名、证件号、卡号均为**程序合成**，不对应任何真实客户；制度文档为教学用虚构文本，不构成业务依据。

---

## 2. 快速开始（Windows + Docker Desktop）

前置：Docker Desktop 已启动；工作区已带 JDK 21 / Maven 3.9（`rtf-lake\.middleware`），或本机有 `JAVA_HOME` / `mvn`。

```powershell
# 在 bank-rag-lab 目录
.\demo.cmd
```

> `.cmd` 只是用 `-ExecutionPolicy Bypass` 调用同名 `.ps1`，避免 Windows 默认“禁止运行脚本”的策略拦截。高级用法可以直接运行 `scripts\*.ps1`。

`demo.cmd` 会依次：

1. 创建 `.venv` 并安装 pandas；
2. 生成模拟脏数据，跑清洗流水线，产出 `etl/output/quality_report.md`；
3. Maven 打包；
4. `docker compose up -d --build` 启动 MySQL / Redis / Elasticsearch / 应用；
5. 等待 `http://127.0.0.1:8090/api/health` 就绪并打开浏览器。

不想自动打开浏览器：

```powershell
.\etl.cmd
.\up.cmd
```

停止：

```powershell
.\down.cmd          # 保留数据卷
.\down.cmd -RemoveVolumes  # 清空 MySQL/ES 数据
```

### 端口

| 服务 | 宿主机端口 | 说明 |
| --- | ---: | --- |
| 应用 / 前端 | 8090 | http://127.0.0.1:8090 |
| MySQL | 3316 | 库 `bank_rag`，用户 `bank/bank123` |
| Redis | 6380 | 问答缓存 |
| Elasticsearch | 9210 | 索引 `bank_kb` |
| RabbitMQ | 5673 / 15673 | 异步重建索引，管理台 `bank/bank123` |
| RTF 源库 MySQL | 3317 | `test` 库：`test_usermessage` / `test_studentscore` / `kb_document` |

> 端口特意错开本机已有的 3306/6379/9200/8080，避免和你的课程项目冲突。

---

## 3. 演示问题

打开页面后可以直接点建议问题，或输入：

- 首套房首付比例是多少？
- 二套房首付比例是多少？
- 房贷提前还款违约金怎么收？
- 信用卡免息还款期最长多少天？
- 信用卡最低还款额是账单金额的多少？
- R3 理财产品适合什么类型的投资者？
- 65 岁以上客户购买 R3 理财有什么特殊要求？
- 反洗钱尽职调查需要识别谁？
- 可疑交易报告应在几个工作日内提交？
- 手机银行 UKey 认证的单笔限额是多少？
- 征信异议一般多久处理完成？
- 存款保险最高偿付限额是多少？
- 客户数据可以出境吗？
- 小微企业贷款审批时限是多久？
- 银行卡补卡工本费是多少？

每个回答下方都有**引用卡片**（文档、章节、原文片段、生效日期、相关度）；点“没帮助”会进入 bad case 池。

---

## 4. 架构

```mermaid
flowchart LR
    subgraph DATA["数据治理层（Python）"]
        A1["原始脏数据<br/>customers / transactions / FAQ"]
        A2["清洗规则<br/>去重·校验·脱敏·异常值"]
        A3["质量报告<br/>quality_report.md/json"]
        A1 --> A2 --> A3
    end

    subgraph KB["知识库层（Java）"]
        B1["制度文档 MD/PDF/DOCX"]
        B2["解析 + 章节切片<br/>450 字 / 70 字重叠"]
        B3["哈希向量 512 维<br/>（可替换 bge-m3）"]
        B4[("Elasticsearch 7.6<br/>BM25 + dense_vector")]
        B1 --> B2 --> B3 --> B4
    end

    subgraph QA["问答层（Spring Boot + Spring AI）"]
        C1["问题理解<br/>同义词/领域识别"]
        C2["BM25 Top30 + 向量 Top30"]
        C3["RRF 融合 + 重排 + 截断"]
        C4["Prompt 组装<br/>强约束 + 引用编号"]
        C5["Spring AI ChatClient<br/>DeepSeek / OpenAI 兼容"]
        C6["离线抽取兜底"]
        C1 --> C2 --> C3 --> C4 --> C5
        C4 --> C6
    end

    subgraph LOOP["闭环层"]
        D1[("MySQL<br/>文档/会话/反馈/评测")]
        D2[("Redis<br/>10 分钟答案缓存")]
        D3["Golden Dataset 30 条<br/>Recall@5 / MRR / 覆盖"]
        D4["反馈点赞点踩<br/>bad case 复盘"]
        D1 --- D3 --- D4
    end

    A3 -. 质量报告展示 .-> C1
    B4 --> C2
    C5 --> D1
    C6 --> D1
    C1 --> D2
    D4 --> D3
```

### 一次问答的链路

```
问题
 → 查询理解（同义词扩展 + 领域识别 + 关键词）
 → ES BM25 Top30（title^2 / heading^3 / content，most_fields）
 → ES 向量 Top30（script_score + cosineSimilarity）
 → RRF 融合（BM25 0.65 / 向量 0.35，k=60）
 → 规则重排（领域、标题、章节、精确匹配）
 → 同文档最多 2 个切片 + 相对分数截断
 → 拼 Prompt（只允许依据资料、必须引用、资料不足要拒答）
 → Spring AI ChatClient（DeepSeek/OpenAI 兼容）
 → 失败/未配置 Key → 抽取式兜底（引用原文句子）
 → 落库 + Redis 缓存 + 返回前端
```

---

## 5. JD 要求 → 项目证据

| JD 要求 | 本项目对应实现 | 代码/入口 |
| --- | --- | --- |
| RAG 系统优化：文档解析、智能分块、混合检索、Rerank | 章节切片 + 句子打包 + 70 字重叠；BM25 + 向量 + RRF + 规则重排 + 截断 | `DocumentChunker`、`HybridRetriever`、`EsClient` |
| 数据闭环与评估：反馈、Golden Dataset、Eval Pipeline | 点赞点踩落库；30 条 Golden Set；Recall@5 / MRR / 关键词覆盖；评测历史 | `FeedbackService`、`EvalService`、`eval/golden-set.jsonl` |
| 技术探索：LLM、Agent、AI Coding | Spring AI ChatClient；预留 Agent 工具扩展；全项目由 AI 辅助开发并保留设计文档 | `LlmService`、`docs/02-架构设计.md` |
| 计算机基础、系统设计、代码质量 | 分层架构、DTO/异常处理、单测、可审计规则 | `src/main/java`、`src/test/java` |
| 后端与分布式：Java/Python、微服务、MQ、缓存、Docker/K8s | Java 21 + Spring Boot 3.5；Python ETL；Redis 缓存；RabbitMQ 异步重建索引；Docker Compose + K8s 清单 | `docker-compose.yml`、`k8s/` |
| LLM 应用：Spring AI / LangChain 等，Agent/RAG 落地 | Spring AI 模型适配；RAG 全链路；拒答/引用/合规 Prompt | `PromptBuilder`、`AnswerEngine` |
| 数据与检索：Milvus/Qdrant/ES、数据清洗/ETL | pandas 清洗流水线；ES 7.6 文本+向量；`EmbeddingModel` 可替换 | `etl/clean_pipeline.py`、`HashingEmbeddingModel` |
| 业务与协作：复杂需求 → 可落地方案 | 银行制度域建模、密级/生效日期、合规提示、面试讲法 | `docs/01-JD分析与岗位画像.md` |

> 说明：JD 写的是“LangChain / LangGraph / LlamaIndex / Semantic Kernel / Spring AI 等框架之一”。本项目选 **Spring AI**，与你现有 Java 基础一致；LangChain 的概念（DocumentLoader / TextSplitter / Retriever / Chain）在本项目里都有对应实现，面试时可以做映射。

### 与 rtf-lake 的关系

`rtf-lake` 是实时数据湖，负责“MySQL binlog → Kafka/RTF → HDFS”；本项目是 AI 应用层，负责“文档/知识 → 检索 → 问答 → 评测”。两者通过 **RTF 源库 + `RtfData` 契约 + binlog** 串起来：

```text
MySQL 源库（test）→ binlog（ROW）→ RtfBinlogListener → RtfEvent → IngestService → ES → /api/chat
```

页面“RTF 数据源”可以看源表、预览数据、批量同步、模拟变更；详见 [RTF 集成说明](docs/07-RTF集成说明.md)。

---

## 6. 评测结果（当前基线）

运行 `POST /api/eval/run?limit=30&useLlm=false`：

| 指标 | 结果 | 含义 |
| --- | ---: | --- |
| Recall@5 | **100%** | 30 条问题的期望文档都进入前 5 |
| MRR | **1.000** | 正确文档基本排在第 1 |
| 答案要点覆盖 | **100%** | Golden Set 关键词全部出现在回答中 |
| 平均耗时 | **~27 ms** | 本地 ES + 抽取式回答，不含公网模型延迟 |

**必须诚实说明**：这是 30 条自建小样本、抽取式回答的基线，不代表真实生产效果。它的价值是：

- 证明评测链路可复现、指标可回归；
- 证明检索/切片/重排可调参；
- 下一步应接入 LLM 生成、扩大 Golden Set、加入人工标注与忠实度评估（faithfulness / answer relevancy）。

---

## 7. 技术栈

- **后端**：Java 21、Spring Boot 3.5、Spring AI 1.1、Spring Data JPA、Spring Data Redis、Actuator
- **数据**：MySQL 8.0、Elasticsearch 7.6.2、Redis 7
- **ETL**：Python 3.12、pandas 3.x
- **前端**：原生 HTML/CSS/JS（无构建步骤，Spring Boot 静态资源）
- **部署**：Docker Compose、K8s 清单
- **检索**：BM25（cjk_bigram）+ 512 维哈希向量 + RRF + 规则重排
- **模型**：DeepSeek / OpenAI 兼容接口（Spring AI），无 Key 时抽取式兜底

> 为什么 ES 用 7.6？本机已有镜像、启动快；实验数据只有 62 个切片，用 `script_score + cosineSimilarity` 暴力扫描足够。生产数据量大时切 ES 8 的 kNN/HNSW，或 Qdrant/Milvus；`EmbeddingModel` 与 `EsClient` 已隔离，替换成本低。

---

## 8. 目录结构

```
bank-rag-lab/
├─ src/main/java/com/bank/rag/
│  ├─ chat/          # RAG 问答、Prompt、LLM、抽取兜底、缓存
│  ├─ retrieve/      # ES 客户端、混合检索、RRF、查询理解
│  ├─ ingest/        # 文档解析、切片、入库、种子数据
│  ├─ eval/          # Golden Set、评测服务
│  ├─ feedback/      # 点赞点踩、bad case
│  ├─ admin/         # 统计、数据质量报告
│  ├─ domain/        # JPA 实体
│  └─ config/        # 配置
├─ src/main/resources/
│  ├─ static/        # 前端页面
│  ├─ seed/docs.jsonl
│  └─ eval/golden-set.jsonl
├─ etl/
│  ├─ generate_dirty_data.py
│  ├─ clean_pipeline.py
│  ├─ data/raw/      # 脏数据 + 制度文档
│  └─ output/        # 清洗后数据 + 质量报告
├─ docs/             # JD 分析、架构、清洗入门、运行手册、面试讲法
├─ k8s/
├─ scripts/
├─ docker-compose.yml
├─ Dockerfile
└─ pom.xml
```

---

## 9. 配置大模型（可选）

默认 `LLM_ENABLED=false`，不联网也能完整演示。要用 DeepSeek：

```powershell
Copy-Item .env.example .env
# 编辑 .env：
# LLM_ENABLED=true
# LLM_API_KEY=sk-你的key
# LLM_BASE_URL=https://api.deepseek.com
# LLM_MODEL=deepseek-chat

docker compose up -d --build app
```

应用重启后，页面右上角“运行模式”会变成“大模型生成”；模型调用失败会自动降级为抽取式，不影响演示。

---

## 10. 诚实的边界 & 下一步

当前是**教学/作品集级 MVP**，不是生产系统：

- 向量是哈希词法向量，不是语义向量；生产换 bge-m3 / text-embedding-3；
- ES 7.6 用暴力扫描，不是 ANN；生产换 ES 8 kNN / Qdrant / Milvus；
- 权限只做到文档密级字段，没有真正的行级/字段级鉴权；
- 没有接入行内统一认证、审计、脱敏网关；
- RabbitMQ 已用于“异步重建索引”，文档上传解析仍是同步的；下一步把解析也异步化；
- Golden Set 只有 30 条，指标偏乐观。

下一步优先级：

1. 用 bge-m3 替换哈希向量，比较 Recall@5 / MRR；
2. 接入 LLM 生成，增加 faithfulness 人工抽检；
3. 文档解析异步化（RabbitMQ + 状态机）；
4. 按领域拆成 `kb-service` / `chat-service` / `eval-service`，用 Nacos + Gateway；
5. 增加密级鉴权与审计日志，做银行合规版。

---

## 11. 文档

- [JD 分析与岗位画像](docs/01-JD分析与岗位画像.md)
- [架构设计](docs/02-架构设计.md)
- [数据清洗入门（零基础）](docs/03-数据清洗入门.md)
- [运行手册与排错](docs/04-运行手册.md)
- [面试讲法（2 分钟 + 追问）](docs/05-面试讲法.md)
- [两周学习/开发计划](docs/06-两周学习计划.md)
- [RTF 数据湖集成说明](docs/07-RTF集成说明.md)
- [简历重构：ERM 数据中台 → 银行 AI 应用 JD](docs/08-简历重构与银行JD映射.md)
- [面试速成：银行 RAG 项目](docs/09-面试速成-银行RAG项目.md)
