# Changelog

本项目的所有重要变更都记录在此文件中。格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

## [Unreleased]

（暂无）

## [1.0.1] - 2026-12-20

首次公开发布后的整合版本：涵盖开箱即用体验、默认安全策略收紧、Spring Boot 4 / Spring AI 2 升级、工程化与文档补齐。

### 首次体验与启动（新增）

- **无 Key / Qdrant 未连接统一提示**：未配置模型 Key 或模型未装配时，各入口（普通问答、流式问答、RAG 2.0、异步入库任务）统一返回“尚未配置模型 API Key（或 Key 无效）：请在项目根目录 .env 填写/检查 DASHSCOPE_API_KEY 后重启应用（或改用本地 Ollama）”；Qdrant 未连接时返回带启动命令的中文提示；工作台收到缺 Key 错误时会高亮首屏“还差一步”配置卡片。
- **Qdrant 离线日志降噪**：启动时先做 500ms TCP 端口探测，离线只打印一行中文 WARN（附 `docker run` 启动命令），关闭 `io.qdrant` / `io.grpc` 底层 ERROR 堆栈；启动自检与初始化器共享探测结果。
- **启动日志简化**：鉴权关闭时不再打印随机初始管理员密码与 JWT 临时密钥警告，“鉴权已关闭”告警合并为一条；启动末尾新增“现在可以做什么”清单，列出访问地址与模型 Key / Qdrant / 业务存储 / 鉴权的就绪状态。
- **启动脚本**：`start.sh` / `start.bat` 增加端口占用检测（提示用 `SERVER_PORT` 换端口）；服务就绪后自动打开默认浏览器访问工作台（`OPEN_BROWSER=0` 可关闭）；`start.bat` 中文化并提示首次构建需联网 1–3 分钟、Windows 用记事本编辑 `.env`。
- **文档**：新增 [docs/TECHNICAL.md](docs/TECHNICAL.md)（技术栈、实现思路、设计取舍与学习实践路径）与 [docs/USER_GUIDE.md](docs/USER_GUIDE.md)（功能点、使用方式、配置说明、优缺点与常见问题）；README / README_EN 新增预构建镜像一行启动、“2 分钟体验路径”开始前准备（Key + Qdrant）与演示素材使用示例数据的说明；补充 Docker Compose 修改 `.env` 后 `docker compose up -d` 重启说明。

### 安全（默认安全策略改进）

- **移除硬编码默认凭证**：不再内置 `admin123` 密码、固定 JWT 开发密钥与 `viewer/viewer123` 账号。未配置 `SECURITY_PASSWORD` 时首次启动随机生成 16 位管理员密码并仅在启动日志打印一次；未配置 `SECURITY_JWT_SECRET` 时使用进程级随机密钥（重启后已签发 Token 失效）。
- **默认仅监听本机回环地址**：`server.address` 默认 `127.0.0.1`；容器部署由 `Dockerfile` / `docker-compose.yml` 显式设置 `SERVER_ADDRESS=0.0.0.0`，局域网/公网部署需显式放开。
- **登录鉴权默认关闭、可一键开启**：`SECURITY_ENABLED` 默认保持 `false`（本机开箱即用）；设为 `true` 后白名单外接口需要 `Authorization: Bearer <token>`。`prod` profile 会自动开启鉴权与严格模式（`SECURITY_STRICT=true`，要求显式提供 ≥8 位强密码与 ≥32 字节随机 JWT 密钥，否则拒绝启动）。工作台与任务页新增登录门禁（`/js/auth.js`），Token 失效时自动弹出重新登录。
- 新增 `SECURITY_RESET_PASSWORD` 用于重置已有管理员密码；新建用户最小密码长度提升至 8 位；公开路径补全 `/task.html`、`/console.html`，修复强制鉴权下静态页面返回 401 的问题。
- 升级提示：已有 MySQL 数据中的旧账号（如 `admin/admin123`、`viewer/viewer123`）不会自动修改，升级后建议用 `SECURITY_RESET_PASSWORD=true` 重置管理员密码并删除 `viewer`；容器或非本机访问需设置 `SERVER_ADDRESS=0.0.0.0`；需要跨重启保持登录或多实例部署时需显式配置 `SECURITY_JWT_SECRET`。

### 新增（工程化与文档）

- 接入 **Spotless**（Palantir Java Format，绑定 `validate` 阶段，`mvn spotless:apply` 一键格式化）并统一全仓库 Java 格式。
- 接入 **JaCoCo** 覆盖率报告（`mvn test` 自动生成 `target/site/jacoco/index.html`，当前行覆盖约 67%、分支覆盖约 49%）。
- 新增 **Testcontainers** 集成测试 `MySqlPersistenceTest`：用真实 MySQL 8.4 容器验证建表、KV 读写/自增/命名空间、TTL 过期、重连持久化与账号 BCrypt 存储；本机无 Docker 时自动跳过，CI 自动运行。
- 新增演示 GIF（`docs/images/demo.gif`）与带引用的回答截图（`docs/images/cited-answer.png`），并更新中英文 README 展示。

### 修复

- 修正 `MySqlPersistenceTest.keyValueCrudAgainstRealMySql` 的命名空间删除计数断言（删除 `k1` 后仍有 `k2` 与 `counter` 两个键，`deleteNamespace` 应返回 2 而非 1），使 CI 中的真实 MySQL 集成测试稳定通过。
- Docker 镜像工作流补充 `latest` 标签规则（仅默认分支），修复 `ghcr.io/jrliu6969/pi-studio:latest` 停留在旧镜像的问题。

### 变更（依赖与平台升级）

- 升级 Spring Boot `3.4.5 → 4.2.1`（脱离 EOL，官方开源支持至 2027-12）、Spring AI `1.0.0 → 2.1.1`、Spring AI Alibaba `1.0.0.2 → 2.1.0.1`，继续基于 JDK 21 LTS。
- 适配 Spring AI 2.x：各供应商 Options 改用标准 builder 方法（`model/temperature/maxTokens`）；`ChatClient.options()` 传入 Builder；`OllamaOptions` → `OllamaChatOptions`；`spring-ai-advisors-vector-store` → `spring-ai-vector-store-advisor`；配置属性去掉 `.options` 中间层；`TokenTextSplitter` 改用 builder。
- 适配 Spring Boot 4 / Spring Framework 7：自定义重试迁移到内置 `org.springframework.core.retry.RetryTemplate`（`maxRetries(0)` 仍为单次调用不重试）；Actuator Health 改用 `org.springframework.boot.health.contributor`；`ResponseErrorHandler`、`EnvironmentPostProcessor` 新签名；测试改用 `spring-boot-starter-webmvc-test` 的 `AutoConfigureMockMvc`。
- 依赖兼容处理：引入 `spring-boot-jackson2` 保留 Jackson 2 `ObjectMapper` Bean；`springdoc-openapi 2.8.5 → 3.3.0`；将 `swagger-annotations / swagger-models` 对齐到 `3.0.0`，修复 `/v3/api-docs` 报 `Schema.$dynamicRef()` 缺失；`RoutingEmbeddingModel` 补 `@Primary` 解决多 `EmbeddingModel` 注入歧义。
- Docker Compose 与文档中的 Qdrant 镜像升级为 `v1.18.3`，与 Spring AI 2.1 内置 Qdrant 客户端 1.18.0 保持版本兼容。
- 验证：318 个自动化测试通过（0 失败；本机无 Docker 时 Testcontainers 集成测试自动跳过，CI 中执行），实测应用启动、`/flower/health`、`/actuator/health`、`/v3/api-docs` 与 Swagger UI 均正常。

## [1.0.0] - 2026-12-20

首个公开版本。

### 新增

- 对话工作台：多轮会话、流式输出与停止生成、Markdown 渲染、引用折叠、点赞/点踩反馈。
- 四种回答方式：直接回答、查资料回答、仔细查资料（混合检索 + 重排 + 父子切片）、深度思考（拆解 → 检索 → 初稿 → 自检 → 修订）。
- 知识库：PDF / Word / TXT / MD / HTML 上传，扫描件 OCR，异步入库，资料分类与多选范围，内容去重。
- RAG 2.0：向量 + BM25 混合召回、RRF 融合、Query 改写（可选）、Rerank 重排、父切片回填、引用溯源。
- 拍照识别：花卉植物 / 动物 / 物品 3 大领域、30 个细化分支，识花联动知识库。
- AI Agent：模型自主调用工具并返回完整工具轨迹。
- 评测与反馈：内置 20 题评测集、自定义题目、差评转评测候选题、命中率/相关性/忠实度/耗时统计。
- 模型与存储：DashScope / OpenAI 兼容端点 / Ollama；MySQL 与本地内存双存储。
- 工程化：traceId、结构化日志、Actuator 健康/指标端点、限流、答案缓存、额度预算、中文 Swagger、JWT 登录鉴权、任务流工作台与可选本地 Python / Shell 工具。
- 一键启动脚本（`start.sh` / `start.bat`）、Docker Compose、GitHub Actions CI 与 GHCR 镜像工作流。

### 版本说明

- 默认目标运行时为 JDK 21（LTS）；v1.0.0 构建基线为 Spring Boot 3.4.5 / Spring AI 1.0.0 / Spring AI Alibaba 1.0.0.2，已在 1.0.1 中升级为 Spring Boot 4.2.1 / Spring AI 2.1.1 / Spring AI Alibaba 2.1.0.1。
