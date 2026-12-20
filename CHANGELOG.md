# Changelog

本项目的所有重要变更都记录在此文件中。格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

## [Unreleased]

### 变更（依赖与平台升级）

- 升级 Spring Boot `3.4.5 → 4.2.1`（脱离 EOL，官方开源支持至 2027-12）、Spring AI `1.0.0 → 2.1.1`、Spring AI Alibaba `1.0.0.2 → 2.1.0.1`，继续基于 JDK 21 LTS。
- 适配 Spring AI 2.x：各供应商 Options 改用标准 builder 方法（`model/temperature/maxTokens`）；`ChatClient.options()` 传入 Builder；`OllamaOptions` → `OllamaChatOptions`；`spring-ai-advisors-vector-store` → `spring-ai-vector-store-advisor`；配置属性去掉 `.options` 中间层；`TokenTextSplitter` 改用 builder。
- 适配 Spring Boot 4 / Spring Framework 7：自定义重试迁移到内置 `org.springframework.core.retry.RetryTemplate`（`maxRetries(0)` 仍为单次调用不重试）；Actuator Health 改用 `org.springframework.boot.health.contributor`；`ResponseErrorHandler`、`EnvironmentPostProcessor` 新签名；测试改用 `spring-boot-starter-webmvc-test` 的 `AutoConfigureMockMvc`。
- 依赖兼容处理：引入 `spring-boot-jackson2` 保留 Jackson 2 `ObjectMapper` Bean；`springdoc-openapi 2.8.5 → 3.3.0`；将 `swagger-annotations / swagger-models` 对齐到 `3.0.0`，修复 `/v3/api-docs` 报 `Schema.$dynamicRef()` 缺失；`RoutingEmbeddingModel` 补 `@Primary` 解决多 `EmbeddingModel` 注入歧义。
- Docker Compose 与文档中的 Qdrant 镜像升级为 `v1.18.3`，与 Spring AI 2.1 内置 Qdrant 客户端 1.18.0 保持版本兼容。
- 验证：300 个单元测试全部通过（1 跳过）；实测应用启动、`/flower/health`、`/actuator/health`、`/v3/api-docs`（57 个接口）与 Swagger UI 均正常。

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

- 默认目标运行时为 JDK 21（LTS）；v1.0.0 构建基线为 Spring Boot 3.4.5 / Spring AI 1.0.0 / Spring AI Alibaba 1.0.0.2，已在 Unreleased 中升级为 Spring Boot 4.2.1 / Spring AI 2.1.1 / Spring AI Alibaba 2.1.0.1。
