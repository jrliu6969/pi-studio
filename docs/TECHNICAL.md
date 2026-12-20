# PI Studio 技术文档

> 面向想**学习、复刻或二次开发**的读者：这份文档不只列“用了什么”，还会说明每个技术选型的**原因**、关键链路的**实现思路**、做过的**取舍与踩坑**，以及可以自己动手实践的路径。
>
> 想先跑起来用一遍，请看 [使用文档](USER_GUIDE.md)；启动与部署细节见 [STARTUP.md](STARTUP.md)。

## 1. 项目定位与总体架构

PI Studio 是一个**开源、可自托管的中文 AI 问答与知识库工作台**：把 PDF / Word / Markdown 等资料放进知识库，模型会带着引用回答问题；同时提供流式对话、深度思考任务流、拍照识别、AI Agent、评测与反馈闭环。

设计上刻意保持**单体应用 + 少量可选外部依赖**：

- 必需：JDK 21、一个模型供应商（默认阿里云百炼 DashScope，也可切 OpenAI 兼容端点或本地 Ollama）。
- 可选：Qdrant（向量库，离线时降级为仅“直接回答”）、MySQL（不配置时自动降级本地内存）。
- 前端：三个原生 HTML 页面（`index.html`、`task.html`、`console.html`），零构建直接由 Spring Boot 托管。

```text
                    浏览器（原生 HTML/CSS/JS，fetch + SSE）
                               │  HTTP / JSON / text/event-stream
┌──────────────────────────────▼──────────────────────────────────────────┐
│                        Spring Boot 4.2.1（Servlet / Tomcat）             │
│  Filter 链：TraceIdFilter → JwtAuthenticationFilter（可选）→ ...          │
│  Controller 层：/chat、/rag/v2、/rag/advanced、/agent、/flower、          │
│                 /recognition、/multimodal、/eval、/feedback、/system ... │
│  Service 编排层：ChatServiceImpl（统一入口与模式路由）                     │
│   ├── DirectChatService        直接回答（不碰向量库）                     │
│   ├── RagQaService             基础 RAG（QuestionAnswerAdvisor）          │
│   ├── AdvancedRagService       仔细查资料（检索增强 + 重排 + OCR + 去重）  │
│   ├── Rag2Service              RAG 2.0（混合检索 + 父子切片 + 显式注入）    │
│   ├── DeepThinkService         深度思考任务流（拆解/检索/初稿/自检/修订）   │
│   ├── AgentService             工具调用循环 + 轨迹采集                     │
│   └── Vision / Flower / Recognition / Multimodal  视觉识别与多模态问答     │
│  横切能力：AiUsageMeter 额度、AnswerCache 缓存、RateLimit、PersistentState │
│  基础设施：KeyValueStore（MySQL / 内存）、VectorStore（Qdrant）、          │
│           ChatModel/EmbeddingModel 路由、Actuator 健康与指标              │
└───────────────┬───────────────────────┬─────────────────┬───────────────┘
                │ Spring AI ChatClient  │ Qdrant gRPC     │ JDBC / HikariCP
        ┌───────▼────────┐      ┌───────▼───────┐  ┌──────▼─────────────┐
        │ DashScope /    │      │ Qdrant v1.18  │  │ MySQL 8（可选）     │
        │ OpenAI 兼容 /  │      │ 向量 + 元数据  │  │ 业务 KV / 会话 /    │
        │ Ollama 本地    │      └───────────────┘  │ 账号 / 索引持久化   │
        └────────────────┘                         └────────────────────┘
```

统一问答入口 `POST /chat/ask` 与 `POST /chat/stream` 的 `mode` 路由关系：

| mode | 实际链路 | 是否访问 Qdrant |
|---|---|---|
| `basic` | `DirectChatService` + 会话历史 | 否 |
| `advanced`（默认） | `AdvancedRagServiceImpl`（Advisor + 重排 + OCR + 缓存） | 是 |
| `rag2` | `Rag2ServiceImpl`（混合检索 + RRF + Rerank + 父子切片） | 是 |
| `deep` | `DeepThinkServiceImpl`（任务流，可选用 Python / Shell 工具） | 是 |

## 2. 技术栈总览与选型原因

| 层次 | 技术 / 版本 | 在本项目中的用途 | 选型原因 |
|---|---|---|---|
| 运行时 | **JDK 21（LTS）** | 语言与运行时基线 | 虚拟线程已稳定、LTS 支持周期长；Spring Boot 4 最低要求 JDK 17，取 21 更适合长期维护 |
| 基础框架 | **Spring Boot 4.2.1**（Spring Framework 7.1.1、Spring Security 7、Jackson 3） | Web、依赖注入、自动配置、Actuator、打包 | 升级脱离已 EOL 的 3.4.x；示例工程也用于验证新版本迁移路径 |
| AI 框架 | **Spring AI 2.1.1** + **Spring AI Alibaba 2.1.0.1** | `ChatClient`、`VectorStore`、`@Tool` 工具调用、DashScope 接入、Rerank、文档解析 | 统一不同模型供应商的调用接口；Alibaba starter 提供 DashScope 多模态、Rerank 与 PDF 解析 |
| Web | **Spring Web MVC** + `spring-boot-starter-webflux` 提供的 Reactor | REST 接口 + `Flux` 流式 SSE | 主体保持阻塞式 MVC 便于调试；流式接口用 Reactor `Flux` 输出 `text/event-stream`，由 Spring MVC 的响应式返回值处理适配，不另起 WebFlux 容器 |
| 向量库 | **Qdrant v1.18.3**（Java 客户端 1.18.0） | 向量存储、相似度检索、元数据过滤 | 单二进制 / 单容器即可运行、gRPC 性能好、payload 过滤条件丰富，适合“资料分类 + 租户”过滤 |
| 关系存储 | **MySQL 8 + mysql-connector-j + HikariCP** | 业务状态 KV 存储、账号、会话、反馈、BM25 索引持久化 | 只做一张通用 KV 表 + 少量自增/过期语义，避免 ORM 复杂度；不使用 JPA/MyBatis |
| 文档解析 | **Apache Tika**（`spring-ai-tika-document-reader`） + **PDFBox** | PDF / Word / HTML / TXT / MD 文本抽取；扫描件 PDF 渲染 | Tika 统一异构文档格式；PDFBox 在文本层为空时把页面渲染成图片交给视觉模型 OCR |
| API 文档 | **springdoc-openapi 3.3.0**（对齐 swagger-core 3.0.0） | `/swagger-ui.html`、`/v3/api-docs`、中文接口说明 | 注解驱动、与 Spring Boot 4 适配；同时保留轻量 `/api-docs` 兜底接口目录 |
| 安全 | **Spring Security 7** + 自研 HS256 JWT + BCrypt | 可选登录鉴权、白名单、CORS、无状态 API | 默认关闭鉴权保证本机开箱即用；开启后标准过滤器链接入，Token 实现不引第三方依赖 |
| 可观测 | **Spring Boot Actuator** + Micrometer + Logback 自定义 JSON Layout | 健康检查、指标、traceId 日志 | 用已有 Jackson 手写 JSON Layout，避免额外日志编码器依赖，保持离线可构建 |
| 测试 | **JUnit 5、Mockito、AssertJ、Spring Boot Test、Testcontainers 2.x** | 单元 / MVC / 集成 / 真实 MySQL 容器测试 | 单测全部 mock，不依赖 Key / Qdrant；Testcontainers 在 CI 验证真实 MySQL 行为 |
| 质量工具 | **Spotless 3.4.0（Palantir Java Format）**、**JaCoCo 0.8.16**、GitHub Actions（CI / CodeQL / Docker+GHRC） | 格式门禁、覆盖率报告、自动构建与安全扫描 | `validate` 阶段强制格式一致；覆盖率可视化；镜像随主分支自动发布 |
| 前端 | 原生 HTML + CSS + JavaScript（无框架、无打包） | 三个工作台页面 + 共享 `js/auth.js` | 零构建、克隆即读；避免为简单页面引入 Node 工具链；兼容低门槛二次修改 |

### 2.1 Spring Boot 4 / Spring AI 2 迁移要点（可复用的经验）

从 Spring Boot 3.4.5 / Spring AI 1.0 升级到当前基线时，主要适配点：

1. **Options API 统一**：Spring AI 2.x 各供应商 Options 改用标准 builder（`model/temperature/maxTokens`），删除旧的 `withXxx` 风格；`OllamaOptions` 改为 `OllamaChatOptions`；模块名 `spring-ai-advisors-vector-store` 改为 `spring-ai-vector-store-advisor`。
2. **重试机制更换**：Spring AI 2.x 使用 Spring Framework 7 自带的 `org.springframework.core.retry.RetryTemplate`，不再依赖 `spring-retry`。项目用 `AiRetryConfig` 自定义（`maxRetries(0)`，即由业务层自己控制语义），并保留 `AiLastError` 记录最后一次失败。
3. **Health API 迁移**：自定义健康检查改用 `org.springframework.boot.health.contributor.Health / Status`。
4. **Servlet / Bootstrap 新签名**：`ResponseErrorHandler.handleError(URI, HttpStatusCode, ClientHttpResponse)`、`EnvironmentPostProcessor` 均按新接口实现。
5. **Jackson 3 过渡**：Spring Boot 4 默认 Jackson 3（`tools.jackson`），大量既有代码仍用 Jackson 2 API。为避免一次性大改，引入官方 `spring-boot-jackson2` 兼容模块保留 `com.fasterxml.jackson.databind.ObjectMapper` Bean；这是**有意的技术债**（见 §10）。
6. **Swagger 依赖冲突**：springdoc 3.x 依赖 swagger-core 3.0.0，但 OpenAI 客户端传递的 `swagger-annotations 2.2.x` 会因 Maven“最近优先”覆盖它，导致 `/v3/api-docs` 报 `Schema.$dynamicRef()` 缺失。解决：在 `dependencyManagement` 固定 `swagger-annotations/models 3.0.0`，并排除重复的 `swagger-annotations-jakarta`。
7. **测试拆分**：`@AutoConfigureMockMvc` 等 WebMvc 测试支持迁到独立模块 `spring-boot-starter-webmvc-test`。

## 3. 多模型供应商路由设计

**问题**：同时引入 DashScope、OpenAI 兼容、Ollama 三个 starter 后，容器里会出现多个 `ChatModel` / `EmbeddingModel` Bean，业务注入会歧义；而且如果启动时就急切注入未选中的供应商（例如切到 OpenAI 却没配 DashScope Key），应用可能直接启动失败。

**方案**：

- `RoutingChatModel` 与 `RoutingEmbeddingModel` 标注 `@Component` + `@Primary`，业务层只看到唯一 Bean。
- 内部**不注入三个具体模型**，而是持有 `ApplicationContext`，根据 `ModelRouterProperties.provider()` 懒解析 Bean 名称（`dashscopeChatModel` / `openAiChatModel` / `ollamaChatModel`），只在实际调用时获取当前供应商。未选中供应商不会在启动期初始化。
- `ModelOptionsFactory` 按供应商构造各自 Options：DashScope 视觉调用必须带 `multiModel(true)` 才能接收图片，OpenAI/Ollama 原生支持图片则无需该开关；通用 builder 会丢失这种差异，因此按供应商分支处理。`visionOptions` 在非 DashScope 供应商下不会错传 DashScope 的模型名。
- 模型名、供应商全部来自配置（`app.ai-provider`、`AI_CHAT_MODEL`、`AI_VISION_MODEL` 等），切换供应商无需改代码。

**学习点**：当多个自动配置向容器注册同类型 Bean 时，`@Primary` 委托 + 按名称懒查找，是比 `@ConditionalOnProperty` 拆分 starter 更轻的兼容方案；代价是配置错误要到调用时才暴露，因此配套 `StartupSelfCheck` 在启动日志里明确打印当前供应商与 Key 是否就绪。

## 4. 统一问答与真流式 SSE

### 4.1 会话与服务端历史

- `ConversationStore` 维护会话与消息；`ChatServiceImpl` 在每次提问时先把用户问题写入历史，再取最近历史（上限 20 条）拼进上下文，回答完成后再写入助手消息。
- 会话、消息本身存在 `ConversationStore` 中，底层通过 `KeyValueStore` 落库（MySQL 或内存）。
- `ChatController` 暴露两个端点：`/chat/ask` 同步返回 `ChatAnswer`，`/chat/stream` 返回 `Flux<ChatStreamEvent>`（`text/event-stream`）。

### 4.2 流式事件协议

流式接口不是裸文本，而是结构化事件，前端据此渲染时间线、引用和状态：

| 事件类型 | 含义 |
|---|---|
| `meta` | 会话 ID、消息 ID、模式、traceId、标题（首帧） |
| `delta` | 答案文本增量 |
| `references` | 检索到的参考资料（可多帧，覆盖更新） |
| `step` | 深度思考 / 任务流的步骤开始/结束与摘要 |
| `done` | 完成，携带耗时、最终消息 ID 等 |
| `error` | 出错，携带统一后的中文提示 |

实现要点：

1. **延迟订阅**：`stream()` 返回 `Flux.defer(...)`，只有真正订阅时才执行检索/调用，避免控制器返回前就触发副作用。
2. **多段拼接**：`Flux.concat(meta, body).concatWith(done)`，若上游抛错用 `onErrorResume` 转成 `error` 事件；对 `Rag2ServiceImpl` 等旧链路返回的 `StreamResponse` 文本中夹带的错误帧（以“生成回答时发生错误：”或“检索资料时发生错误：”开头）做识别并二次转换为 `error` 事件，保证前端只拿到统一结构。
3. **停止生成**：前端通过 `AbortController` 中断 `fetch`；服务端负责把已经生成的内容按“已完成”落库。深度思考使用 Reactor `Sinks` 把多步异步过程推给同一个响应流。
4. **为什么不用 `EventSource`**：`EventSource` 只支持 GET 且不能自定义 `Authorization` 头；这里需要 POST JSON、携带 Bearer Token，因此前端用 `fetch` + `ReadableStream` 手动解析 SSE 帧。

### 4.3 统一错误提示

`AiErrorResolver` 把所有底层异常归并为用户能行动的中文提示：

- 缺少 / 无效 Key：`尚未配置模型 API Key（或 Key 无效）：请在项目根目录 .env 填写/检查 DASHSCOPE_API_KEY 后重启应用（或改用本地 Ollama）`；
- Qdrant 不可达：带 `docker run` 启动命令的提示，并说明“只使用直接回答不需要 Qdrant”；
- 其他异常保留脱敏后的简短原因。

`GlobalExceptionHandler`、`ChatServiceImpl`、`Rag2Controller`、`AsyncIngestService`、`Rag2ServiceImpl` 都走同一解析器，避免每个入口各写一套错误文案。前端收到缺 Key 提示时会高亮首屏“还差一步”配置卡片。

## 5. RAG 链路：从基础到 RAG 2.0

### 5.1 文档入库（同步与异步）

- 入口：`/rag/advanced/ingest`、`/rag/v2/ingest`、`/rag/ingest/async`（异步）。
- 解析：Tika/PDFBox 抽取文本；扫描件 PDF 文本层为空时，用 PDFBox 按 `PDF_RENDER_DPI` 渲染页面图片，再交给视觉模型 OCR（页数受 `OCR_MAX_PAGES` 限制，避免费用失控）。
- 切分：基础链路使用 Spring AI `TokenTextSplitter`；RAG 2.0 使用自研 `ParentChildSplitter`（子切片约 300 字符用于精确召回，父切片约 1200 字符在命中后回填完整上下文，重叠 60 字符）。
- 元数据：`organId`（租户隔离）、`category`（资料分类）、`filename`、`docId` 等；检索过滤基于这些字段。
- 去重：按内容 SHA-256 生成切片指纹（租户 + 内容哈希），重复切片不再重复 embedding；`DocumentRegistry` 登记文档信息用于治理列表与重复检测。
- 异步：`AsyncIngestService` 使用独立 `ingestExecutor` 线程池（默认 core=1、max=2、queue=20），提交后立即返回 `jobId`，通过 `/rag/ingest/jobs/{jobId}` 查询进度与结果；任务表上限 200 条，防止内存无限增长。

### 5.2 基础 RAG 与“仔细查资料”

- `RagQaServiceImpl`：使用 Spring AI `QuestionAnswerAdvisor` 完成“检索 → 拼上下文 → 生成”。
- `AdvancedRagServiceImpl`：在 Advisor 基础上增加 `RetrievalRerankAdvisor` 重排、分类过滤、历史上下文、答案缓存、扫描件 OCR 与切片去重；删除文档时联动清理 BM25 索引与注册表。

### 5.3 RAG 2.0：自研可观测编排

RAG 2.0 的定位是**把 RAG 每一步摊开、可控可降级**，因此没有把整个流程封装成黑盒 Advisor，而是由 `Rag2ServiceImpl` 显式编排：

```text
Query 改写（可选，QueryRewriter）
   │
   ├─ 向量召回：VectorStore.similaritySearch(topK=12, threshold=0.35，带租户/分类过滤)
   └─ 关键词召回：Bm25Index.search(topK=12)  ← 中文分词 ChineseTokenizer + BM25
   │
RRF 融合：score(d) = Σ 1/(60 + rank_i(d))，取前 fuseTopK=8
   │
Rerank（DashScope RerankModel，硬超时保护）——仅 dashscope 且开启时生效，失败/超时退回 RRF 排序
   │
父子上下文回填：命中子切片 → 取父切片全文（受开关控制）
   │
显式注入上下文 + 要求标注【1】【2】编号生成答案 → 生成引用列表
```

关键设计：

- **RRF（Reciprocal Rank Fusion）**：向量分数与 BM25 分数量纲不同，RRF 只看排名，不需要归一化调参；`k=60` 是常用经验值。
- **双向降级**：向量召回失败（Qdrant 离线）自动只用 BM25；BM25 不可用则只用向量；Rerank 超时/失败退回 RRF 顺序，不阻断回答。
- **阶段计时**：输出 `queries`、`retrievalTraces` 与各阶段耗时（Query 改写 / 混合检索 / Rerank），前端可展示检索细节，便于调优。
- **持久化与重建**：`Bm25Persistence` 把 BM25 索引写入 KV 存储，重启可恢复；`/rag/v2/reindex` 支持重建，设置硬超时（默认 5s）避免 Qdrant 离线时接口卡死。
- **可选特性开关**：`RAG2_QUERY_REWRITE`（默认关，省一次模型调用）、`RAG2_RERANK`、`RAG2_PARENT_CHILD`、`RAG2_DEDUPE` 等全部可配置。

## 6. 深度思考任务流

`DeepThinkServiceImpl` 把一次复杂问答拆成显式阶段，并通过 `ChatStreamEvent.step` 实时推给前端：

1. **拆解（PLAN）**：要求模型输出严格 JSON `{"steps":[...],"python":"","shell":""}`；解析失败时降级为直接回答，不把解析异常抛给用户。
2. **检索（EVIDENCE）**：用 `HybridRetriever` 对每一步问题做混合检索，限制证据条数（`DEEP_THINK_MAX_EVIDENCE`）。
3. **可选工具**：`CodeExecutionService`（本地 Python 计算）与 `ShellCommandService`（只读诊断命令）；两者**默认关闭**，各自有命令黑名单、超时、输出长度截断与临时目录约束，且明确不是安全沙箱，只建议在可信环境开启。
4. **初稿（DRAFT）**：把证据按【1】【2】编号提供给模型写初稿。
5. **自检（VERIFY）**：让模型以“审稿人”身份输出 JSON `{"issues":[...],"answer":"..."}`；如发现问题且未给出修正版，则进入**修订（REVISE）**，最多 `DEEP_THINK_MAX_REVISION_ROUNDS` 轮。
6. **收尾**：格式化输出最终答案与引用，写入会话历史。

实现上采用 `Flux.defer` + 线程池（`aiCallExecutor`）执行阻塞的模型调用，用 `Sinks.Many` 将步骤事件汇聚到响应流，避免阻塞 Servlet 线程。

## 7. AI Agent 与工具调用

- 工具通过 Spring AI 的 `@Tool` / `@ToolParam` 注解暴露在 `AgentTools` 中：识花（`recognizeFlower`）、知识库问答（`searchKnowledgeBase`）、文档片段检索（`retrieveDocuments`）、系统状态查询等。
- `AgentServiceImpl` 用 `ChatClient.builder(...).defaultTools(agentTools)` 注册工具；模型自行决定是否/调用哪个工具，Spring AI 负责“模型 → 工具 → 模型”的多轮循环。
- `ToolTraceContext` 记录每次工具调用的名称、参数、结果摘要与耗时，随响应返回给前端展示完整轨迹；工具内部异常一律转成友好文本并记录，绝不把堆栈透传给模型或前端。
- 支持多轮会话历史（`AGENT_MAX_HISTORY_TURNS`）与 `AGENT_ENABLED` 开关。

## 8. 视觉识别与多模态

- `DashScopeVisionClient` 直连 DashScope 多模态接口（独立超时：连接 5s、读取 30s，默认总超时 15s），与 `ChatClient` 链路分离，便于单独控制超时和重试。
- `FlowerServiceImpl`：识花前对图片做压缩（最长边 512、JPEG 质量 0.7）降低延迟与 token；结果进入 `ImageCache`（按图片哈希缓存，默认 10 分钟、最多 1000 条），并有连续失败计数与熔断保护。
- `RecognitionCatalog` 定义花卉植物 / 动物 / 物品 3 大领域、30 个细化分支；`RecognitionController` 统一按领域/分支识别。
- `MultimodalServiceImpl` 支持多图问答、病害诊断与 `flower-rag`（识别出花名后自动构造追问并在知识库中检索）。
- 识花联动知识库属于 DashScope 原生能力，切换 OpenAI / Ollama 时会自动降级。

## 9. 存储抽象与降级策略

**目标**：让“没有 MySQL 也能跑，有 MySQL 就持久化”，同时不引入 ORM 复杂度。

- `KeyValueStore` 接口提供 `get / put(含 TTL) / delete / increment / entries`，两个实现：
  - `InMemoryKeyValueStore`：`ConcurrentHashMap` + 过期时间，重启即失。
  - `MysqlKeyValueStore`：基于 HikariCP 与单张 KV 表（`namespace + key + value + expire_at`），启动时自动执行 `src/main/resources/db/schema.sql`；`increment` 用原子 SQL 语句保留 TTL。
- `StoreConfig` 按 `STORE_TYPE` 装配：
  - `auto`（默认）：配置了 `MYSQL_PASSWORD` 且连接成功 → MySQL；否则降级内存并打印醒目 WARN；
  - `mysql`：优先 MySQL，`STORE_FALLBACK_MEMORY=false` 时连接失败直接启动失败；
  - `memory`：始终内存。
- 异常消息中若意外包含数据库密码，`redact()` 会替换为 `***`。
- `PersistentState` 是可选注入的薄封装：有 `KeyValueStore` 时持久化额度计数、限流计数、JWT 黑名单；没有（如直接 `new` 的单测）时自动退回内存，且所有读写异常都只告警不抛错。这样既不改存量组件构造签名，又实现状态持久化。

**局限**：KV 表不适合复杂关系查询；当前数据量级（单租户/小团队）足够，若要做多租户管理后台或大规模检索，应换成正式表结构或独立数据库。

## 10. 安全设计

### 10.1 默认安全策略

- **默认仅监听 `127.0.0.1`**，避免本机运行被局域网无意访问；容器/对外部署需显式设 `SERVER_ADDRESS=0.0.0.0`。
- **默认关闭登录鉴权**（`SECURITY_ENABLED=false`），降低首次体验门槛；只要开启鉴权或使用 `prod` profile，即进入保护模式。
- **无硬编码凭证**：仓库中没有默认密码、固定 JWT 密钥或内置弱账号。
  - 未设置 `SECURITY_PASSWORD`：首次启动随机生成 16 位管理员密码，仅在启动日志打印一次；
  - 未设置 `SECURITY_JWT_SECRET`：使用进程级随机密钥（重启后旧 Token 失效）；
  - `SECURITY_RESET_PASSWORD=true` 可重置管理员密码；
  - 新用户密码至少 8 位，BCrypt 存储。
- **严格模式**（`SECURITY_STRICT=true`，`prod` profile 自动开启）：要求显式提供 ≥8 位强密码（且不能是 `admin123`）与 ≥32 字节随机 JWT 密钥，否则**启动即失败**，避免带着缺省凭证上线。

### 10.2 鉴权实现

- `JwtTokenService` 用 JDK 自带 `HmacSHA256` 手写 JWT（Header/Payload/Base64URL/签名），声明含 `sub/iat/jti/exp/roles`，零第三方依赖，离线可构建；支持黑名单（登出后立即失效），黑名单通过 `PersistentState` 持久化。
- `JwtAuthenticationFilter` 不标 `@Component`，由 `SecurityConfig` 手动加入过滤器链，避免被 Servlet 容器重复注册执行两次。
- 放行模式（`enabled=false`）下仍会解析有效 Token 供前端展示当前用户，无效 Token 静默忽略；强制模式下无效 Token 返回 HTTP 401 + `Result{code:401}`。
- `SecurityFilterChain`：`STATELESS`、关闭 CSRF / 表单登录 / HTTP Basic / 默认 logout；`AuthenticationEntryPoint` 与 `AccessDeniedHandler` 统一输出 JSON；CORS 默认只允许 `localhost` / `127.0.0.1` 任意端口，可用 `SECURITY_ALLOWED_ORIGINS` 扩展。
- 白名单包含静态页面、登录/状态接口、健康检查接口与 API 文档等；`/api/auth/login` 的认证基于 `DaoAuthenticationProvider` + `UserDetailsService`（从 `UserStore` 读取账号）。

### 10.3 限流与其他防护

- `@RateLimit(key, timeWindow, maxRequests, byTenant)` 注解 + `RateLimitInterceptor` 实现固定窗口限流；默认按 IP，可切按租户（`X-Organ-Id` / `organId`），超限返回 429 + JSON；计数可按需持久化。
- 代理头（`X-Forwarded-For`）默认不信任，需 `RATE_LIMIT_TRUST_PROXY=true` 显式开启，防止伪造 IP 绕过限流。
- `/flower/recognize?path=` 默认禁止读取服务端本地文件（`FLOWER_ALLOW_LOCAL_PATH=false`）。
- 上传大小限制 10MB；校验租户 ID（`TenantValidator`）、分类归一化（`CategoryUtil`）。
- 日志与只读状态接口只输出“是否已配置 Key”，不返回密钥值。

## 11. 可观测性与启动自检

- **traceId**：`TraceIdFilter`（最高优先级）从 `X-Trace-Id` 透传或生成 16 位 ID，写入 MDC 与响应头；`TraceContext` 在异步线程间显式传递；日志格式带 `[traceId]`，可按 ID 串起整条链路。
- **结构化日志**：控制台保持带 traceId 的可读文本格式；文件日志 `logs/pi-studio.log` 与 `logs/error.log`（仅 ERROR）由 `JsonLogLayout` 逐行输出单行 JSON（时间、级别、线程、类名、traceId、消息、异常摘要），按天 + 50MB 滚动、保留 30 天、总量封顶；序列化失败时退化为纯文本，绝不影响业务。配置见 `src/main/resources/logback-spring.xml`。
- **Actuator**：`/actuator/health` 含分组探针 `liveness`（ping、flower）与 `readiness`（ping、flower、modelRouter、storage）；自定义健康指示器包括 `StorageHealthIndicator`（显示 `backend=mysql/memory`）、`ModelRouterHealthIndicator`、`DashScopeHealthIndicator`、`FlowerHealthIndicator`，并注册 Micrometer 指标。
- **启动自检**：`StartupSelfCheck`（`ApplicationRunner`）打印配置摘要与“现在可以做什么”清单；`ConfigAudit` 输出不阻塞启动的风险项；`QdrantConnectivity` 在启动时用 500ms TCP 探测 Qdrant，离线只打印一行中文 WARN，并关闭 `io.qdrant` / `io.grpc` 底层 ERROR 堆栈，避免首次启动日志被刷屏。
- **优雅关闭**：`server.shutdown=graceful`，等待在途请求完成（20s）。

## 12. 缓存与额度统计

- **答案缓存**（`AnswerCache`）：key 由租户 + 问题 + 近期历史指纹组成，TTL 默认 5 分钟、最多 1000 条；失败或兜底答案不写入缓存。
- **语义缓存**（`SemanticAnswerCache`，默认关闭）：对单轮无历史问题，用中文词向量余弦相似度（阈值 0.82）复用相近问法答案；因存在近似误判风险，默认不启用。
- **图片缓存**（`ImageCache`）：识花结果按图片哈希缓存，减少重复调用。
- **额度统计**（`AiUsageMeter`）：应用侧按请求类型（CHAT/VISION/EMBEDDING/RERANK）统计调用次数与估算 token，支持每日预算、预警百分比与强制拒绝开关（`BUDGET_ENFORCE`）。**边界**：这是应用自计数，不等于百炼账户真实余额，token 为估算值。

## 13. 前端实现

- 三个页面：`index.html`（对话工作台）、`task.html`（任务流工作台）、`console.html`（开发者控制台），共享 `js/auth.js` 登录门禁。
- 流式渲染：`fetch` 读取 `ReadableStream`，按 `\n\n` 切分 SSE 帧，解析 `event:` / `data:`，逐帧更新 `delta`、`references`、`step`，完成后渲染 Markdown。
- Markdown 渲染为项目内手写的小型解析器（标题、列表、代码块、行内代码、粗体、链接、表格等），并对 HTML 做转义，避免模型输出注入脚本；引用编号可折叠展开。
- 登录门禁：未登录时弹出登录框；Token 存 `localStorage`（键 `pimode_auth_token`），所有请求自动加 `Authorization`；收到 401 自动清除 Token 并重新弹框。
- 选择原生 JS 的原因：单页逻辑以表单、列表、SSE 渲染为主，无需复杂状态管理；没有构建步骤使“克隆即改”的门槛最低。

## 14. 测试与工程化

- 测试分组：`integration` 标签的测试默认被 Surefire 排除；`MySqlPersistenceTest` 使用 Testcontainers 启动真实 MySQL 8.4 容器，无 Docker 时通过 `@Testcontainers(disabledWithoutDocker = true)` 自动跳过。
- 当前共 **318 个自动化测试**（本机无 Docker 时 4 个跳过：3 个 Testcontainers 用例 + 1 个需真实 MySQL 的契约测试）；JaCoCo 行覆盖率约 **67.5%**、分支覆盖率约 **49.4%**。
- 测试策略：Service 层以 Mockito 为主，不触网、不依赖 Key；Controller 用 `@WebMvcTest` + `MockMvc`；安全模式用 `SecurityPermissiveIntegrationTest` / `SecurityEnforcedIntegrationTest` 分别验证“默认放行”和“强制 401”；端到端脚本（`scripts/e2e-qdrant.mjs`、`e2e-docs.mjs`、`e2e-full.mjs`）在真实环境验证完整链路，用独立测试租户并在结束后清理数据。
- 质量门禁：Spotless（Palantir 格式）绑定 `validate` 阶段，`mvn test` 会先校验格式；CI 在 push/PR 时运行测试、校验 JDK 字节码版本（major 65）、上传测试报告与覆盖率报告；CodeQL 做安全扫描；Docker 工作流构建多阶段镜像（`maven:3.9-eclipse-temurin-21` 构建 → JRE 21 非 root 运行）并推送到 GHCR。

## 15. 设计取舍与可改进方向

### 做得好的地方

- **优雅降级**：Qdrant 离线、MySQL 不可用、Rerank 超时、模型 Key 缺失，都有明确降级路径或可操作提示，不把“环境不完整”变成“启动崩溃”。
- **统一契约**：所有接口统一 `Result` 包装与 traceId；流式接口统一事件协议；错误提示统一由 `AiErrorResolver` 生成。
- **可测试性**：外部依赖几乎都可通过 `@Autowired(required = false)` 可选注入或接口替换，使 300+ 单测在无 Key、无 Docker 环境下稳定通过。
- **可观测性**：检索阶段耗时、工具轨迹、思考步骤、健康分组都直接暴露，便于定位“是模型问题还是检索问题”。

### 已知局限

- 部分 Service 类较大（`Rag2ServiceImpl` 约 758 行、`DeepThinkServiceImpl` 约 668 行、`AdvancedRagServiceImpl` 约 620 行），后续可按“检索 / 生成 / 引用”拆分。
- 仍依赖 `spring-boot-jackson2` 兼容层，待业务代码整体迁移到 Jackson 3 后可移除。
- 限流、缓存为单机内存实现（状态可持久化但无跨实例共享）；多实例部署需要外置到 Redis 等。
- KV 存储不擅长关系查询；BM25 索引为进程内构建，海量文档场景应换专业检索方案。
- 流式对话没有断线重连 / 断点续传；长回答依赖前端 AbortController 停止。
- 深度思考会多次调用模型，耗时与 token 消耗明显高于其他模式，需结合预算开关使用。
- 本地 Python / Shell 工具不是安全沙箱，只适合可信环境。

### 推荐的学习与实践路线

1. 先读 `ChatController` → `ChatServiceImpl.stream()`，理解统一入口和流式事件流。
2. 读 `HybridRetriever` + `Rag2ServiceImpl.retrieveForQuestion()`，自己调整 `RAG2_FUSE_TOPK`、`RAG2_SIM_THRESHOLD` 观察检索结果变化。
3. 读 `DeepThinkServiceImpl` 的提示词与 JSON 解析，尝试增加一个新的思考步骤或修订轮数。
4. 读 `SecurityConfig` + `JwtTokenService` + `UserStore`，开启 `SECURITY_ENABLED=true` 走一遍登录、登出、Token 失效流程。
5. 读 `StoreConfig` / `MysqlKeyValueStore`，用 Testcontainers 测试补充一个带 TTL 的 KV 场景。
6. 动手实践：给 `AgentTools` 增加一个自定义 `@Tool`（例如“查询当前时间”），观察轨迹输出；或新增一个 SSE 事件类型并在前端渲染。

## 16. 关键代码索引

| 主题 | 位置 |
|---|---|
| 统一问答入口 | `controller/ChatController.java`、`service/impl/ChatServiceImpl.java` |
| 模型路由 | `config/model/RoutingChatModel.java`、`RoutingEmbeddingModel.java`、`ModelOptionsFactory.java` |
| 混合检索 / 分词 / 切片 | `rag2/HybridRetriever.java`、`Bm25Index.java`、`ChineseTokenizer.java`、`ParentChildSplitter.java` |
| RAG 2.0 编排 | `service/impl/Rag2ServiceImpl.java`、`rag2/DocumentRegistry.java`、`Bm25Persistence.java` |
| 异步 / 同步入库 | `service/AsyncIngestService.java`、`service/impl/AdvancedRagServiceImpl.java` |
| 深度思考 | `deepthink/DeepThinkServiceImpl.java`、`CodeExecutionService.java`、`ShellCommandService.java` |
| Agent 与工具 | `agent/AgentServiceImpl.java`、`AgentTools.java`、`ToolTraceContext.java` |
| 安全 | `security/SecurityConfig.java`、`JwtAuthenticationFilter.java`、`JwtTokenService.java`、`auth/UserStore.java` |
| 存储 | `store/KeyValueStore.java`、`store/StoreConfig.java`、`store/PersistentState.java`、`store/impl/MysqlKeyValueStore.java` |
| 可观测性 / 启动 | `config/TraceIdFilter.java`、`config/logging/JsonLogLayout.java`、`config/observability/*` |
| 错误统一 | `util/AiErrorResolver.java`、`common/GlobalExceptionHandler.java` |
| 前端 | `src/main/frontend/index.html`、`task.html`、`console.html`、`js/auth.js` |
| 配置 | `src/main/resources/application.yml`、`application-prod.yml`、`.env.example` |
| 数据库脚本 | `src/main/resources/db/schema.sql`、`create_database.sql` |
