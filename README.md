<div align="center">

# PI Studio

**把资料变成会引用的中文问答助手**

开源、可自托管的中文 AI 问答与知识库工作台  
对话式 · 流式回答 · 引用溯源 · 资料分类 · 深度思考 · 拍照识别

[![Java 21](docs/images/badges/java.svg)](pom.xml)
[![Spring Boot 4.2](docs/images/badges/spring-boot.svg)](pom.xml)
[![License MIT](docs/images/badges/license.svg)](LICENSE)
[![Self-hosted](docs/images/badges/self-hosted.svg)](#快速开始)
[![中文文档](docs/images/badges/chinese.svg)](#文档导航)

[![CI](https://github.com/jrliu6969/pi-studio/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/jrliu6969/pi-studio/actions/workflows/ci.yml)
[![Docker](https://github.com/jrliu6969/pi-studio/actions/workflows/docker.yml/badge.svg?branch=main)](https://github.com/jrliu6969/pi-studio/actions/workflows/docker.yml)
[![CodeQL](https://github.com/jrliu6969/pi-studio/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/jrliu6969/pi-studio/actions/workflows/codeql.yml)

[快速开始](#快速开始) · [效果预览](#效果预览) · [核心能力](#核心能力) · [配置说明](#配置说明) · [常见问题](#常见问题)

</div>

<div align="center">

![PI Studio 演示：提问 → 流式回答 → 展开引用（52 秒，示例数据）](docs/images/demo.gif)

[下载高清 MP4](docs/images/demo.mp4)

</div>

> 不是又一个套壳聊天：把 PDF / Word / Markdown 放进知识库，它会**带着出处**回答；资料不够时会直说；**深度思考**会把“拆解问题 → 查资料 → 写初稿 → 自我检查 → 修订”的过程摊开给你看。

## 为什么值得一试

- **答案有据可查**：回答附可展开的参考资料；RAG 2.0 用【1】【2】标注引用编号，来源能对上原文。
- **不会不懂装懂**：资料不足时提示“根据已知信息无法回答”；深度思考会自我检查，发现问题自动补充查证并修订。
- **资料分类，按需提问**：上传时填分类（如「制度流程」「养护手册」），提问前勾选「资料范围」，不再全库瞎找。
- **不是只能聊天**：拍照识花/识物、扫描件 OCR、AI Agent 工具调用、多模态问答都已内置。
- **越用越准**：每条回答可点「有用 / 不太准」，差评可一键转成评测题，控制台直接看命中率、相关性、忠实度和耗时。
- **接地气的部署**：MySQL 可选——没有就自动用本地内存并在启动时提醒；Qdrant 离线也能用「直接回答」；模型支持 DashScope / OpenAI 兼容端点 / 本地 Ollama。

## 快速开始

**环境要求**：JDK 21（LTS，推荐 Temurin 21）+ Maven 3.9+。MySQL 8 和 Qdrant 都是可选项；不想装 JDK 可以直接用 Docker（已装 Docker 可跳到方式零一行启动）。首次本机构建需联网下载依赖，约 1–3 分钟。

### 方式零：直接运行预构建镜像（不 clone、不装 JDK）

已安装 Docker 的话，一条命令即可启动（镜像随 `main` 分支自动构建；首次拉取镜像需要几分钟）：

```bash
docker run -d --name pi-studio -p 127.0.0.1:8080:8080 \
  -e DASHSCOPE_API_KEY=sk-你的百炼Key \
  ghcr.io/jrliu6969/pi-studio:latest
```

然后打开 <http://localhost:8080/>。数据默认存本地内存，重启容器后丢失；需要持久化请用方式二。修改环境变量后先 `docker rm -f pi-studio` 再重新运行上面的命令。没有 Key 时可以去掉 `-e DASHSCOPE_API_KEY=...` 那一行，仍能启动浏览界面，首屏会提示补全配置。

### 方式一：一键启动（无需 Docker）

- **Windows**：双击根目录的 `start.bat`
- **macOS / Linux / Git Bash**：在项目根目录执行 `./start.sh`

脚本会自动检查 JDK 版本，首次运行会把 `.env.example` 复制成 `.env`，服务就绪后自动打开默认浏览器访问 <http://localhost:8080/>（不想自动打开可在启动前设 `OPEN_BROWSER=0`，Windows 先 `set OPEN_BROWSER=0`）。在 `.env` 里填好 `DASHSCOPE_API_KEY` 后重新运行一次脚本即可开始问答。首次启动会联网下载依赖（约 1–3 分钟）；若 8080 被占用，脚本会提示用 `SERVER_PORT=18080 ./start.sh`（Windows 先 `set SERVER_PORT=18080` 再运行 `start.bat`）换端口。

> 方式一只启动应用本身，不包含 Qdrant。想体验知识库上传与查资料，需要按下方「2 分钟体验路径」的“开始前准备”额外启动 Qdrant；只浏览界面或使用「直接回答」则不需要。

> **关于登录**：默认不开启登录鉴权（`SECURITY_ENABLED=false`），本机打开页面即可使用；服务默认只监听 `127.0.0.1`。对外提供服务或多人共用时，请在 `.env` 里设置 `SECURITY_ENABLED=true`（启动日志会打印一次随机初始管理员密码，账号 `admin`），或用 `SPRING_PROFILES_ACTIVE=prod` 自动开启鉴权与严格模式。想使用固定密码，同时设置 `SECURITY_PASSWORD` 即可。

```bash
cp .env.example .env
# 编辑 .env，至少填写：DASHSCOPE_API_KEY=<你的百炼 API Key>
mvn spring-boot:run
```

> 还没有 API Key 也能启动：页面会显示“还差一步”的配置提示；可以先填本地 Ollama（`AI_PROVIDER=ollama`）或者先浏览界面。

### 方式二：Docker Compose 一键启动（应用 + MySQL + Qdrant）

```bash
cp .env.example .env
# 编辑 .env，至少填写 DASHSCOPE_API_KEY 与 MYSQL_PASSWORD
docker compose up -d --build
```

启动后访问 <http://localhost:8080/>。Compose 会等 MySQL 健康检查通过后再启动应用，默认使用 MySQL 持久化。Compose 默认同样不开启鉴权；对外提供服务时在 `.env` 设置 `SECURITY_ENABLED=true`，随机初始管理员密码可在 `docker compose logs app | grep -A4 "初始管理员"` 中查看（或在 `.env` 设置 `SECURITY_PASSWORD`）。

修改 `.env` 后需要重启应用才会生效：在项目根目录执行 `docker compose up -d`（已启动时只会重建变化的服务），或 `docker restart pi-studio-app`。

### 方式三：分别启动依赖（已有环境）

```bash
# 1) 可选：Qdrant（查资料 / 知识库需要；不启动也能用「直接回答」）
docker run -d --name qdrant -p 6333:6333 -p 6334:6334 qdrant/qdrant:v1.18.3

# 2) 启动应用（.env 会被自动读取）
export JAVA_HOME=/path/to/jdk-21
mvn spring-boot:run
```

**MySQL 说明**：默认连接 `localhost:3306/pi_studio`（账号 `pi_studio`）。不配置 `MYSQL_PASSWORD` 或连接失败时，应用会临时使用本地内存，并在启动日志打印 WARN 提醒（重启后数据丢失，`/actuator/health` 的 `storage` 项会显示 `backend=memory`）。要持久化，先按 [docs/MYSQL.md](docs/MYSQL.md) 建库授权；建表 SQL 在 `src/main/resources/db/schema.sql`，启动时自动执行。

## 2 分钟体验路径

仓库自带两份示例资料，欢迎页的前两个示例问题就是按它们准备的。

**开始前准备**（各做一次即可）：

1. `.env` 已填好 `DASHSCOPE_API_KEY` 并重启应用（未填时页面首屏会显示“还差一步”的配置卡片）。
2. 启动 Qdrant（上传与查资料需要；方式一不会自动启动它）：
   ```bash
   docker run -d --name qdrant -p 6333:6333 -p 6334:6334 qdrant/qdrant:v1.18.3
   ```
   没有 Docker 或暂时跳过 Qdrant 时，可跳过第 2 步：仍能浏览界面和使用「直接回答」，只是知识库上传 / 查资料不可用。

**体验步骤**：

1. 打开 <http://localhost:8080/>，点左下角「**知识库资料**」。
2. 上传 `samples/制度流程/差旅报销.md`，分类填 `制度流程`；再上传 `samples/养护手册/月季养护.md`，分类填 `养护手册`。
   （上传/检索需要 Qdrant 在线 + 模型 Key；异步入库一般几秒到几十秒。）
3. 点输入框上方「**资料范围**」，勾选 `制度流程`，选择「查资料回答」，问：`知识库里关于报销流程是怎么规定的？` 展开「参考了 N 份资料」查看引用。
4. 切到「**深度思考**」，问：`如何把一件复杂任务拆成可执行的步骤？` 观察思考步骤时间线。
5. 点左下角「**任务流工作台**」（或直接访问 <http://localhost:8080/task.html>），写下一个复杂任务，看它依次「提出问题 → 拆解 → 查资料/运行工具 → 初稿 → 自检修订 → 最终答案」；需要本机信息时可在可信环境开启 Shell 工具（见下方配置）。
6. 给回答点「有用 / 不太准」；打开左下角「开发者控制台 → 反馈与评测」查看统计并运行评测。

## 效果预览

> 首屏 52 秒录屏与下方截图使用示例数据渲染，展示真实交互流程（提问 → 流式回答 → 展开引用）；配置自己的真实 Key 后输出以本地模型为准。

| 开发者控制台 | 反馈与评测 |
|---|---|
| ![开发者控制台](docs/images/console-overview.png) | ![反馈与评测](docs/images/console-quality.png) |

<details>
<summary>更多截图：带引用的回答、Swagger 中文接口文档</summary>

![带引用的回答（展开参考资料，演示数据）](docs/images/cited-answer.png)

![Swagger 中文接口文档](docs/images/swagger.png)

</details>

## 核心能力

| 模块 | 你能得到什么 |
|---|---|
| **对话工作台** | 多轮会话自动保存、流式输出与停止生成、Markdown 渲染、引用折叠、复制答案、点赞/点踩反馈、会话重命名与删除 |
| **任务流工作台** | 独立页面写任务，持续推进「拆解 → 查资料/运行工具 → 初稿 → 自检修订 → 最终答案」；步骤时间线实时展示，支持停止生成与会话记忆；可选调用本地 Python / Shell 命令（不依赖 Docker，默认关闭） |
| **四种回答方式** | 「直接回答」不查资料、Qdrant 离线可用；「查资料回答」检索后带来源；「仔细查资料」混合检索 + 重排 + 父子切片；「深度思考」拆解 → 检索 → 初稿 → 自检 → 必要时补充查证修订 |
| **知识库** | 上传 PDF / Word / TXT / MD / HTML；扫描件 PDF 自动 OCR；异步入库任务；单篇删除；内容去重；资料分类与多选范围 |
| **RAG 2.0** | 向量 + BM25 混合召回、RRF 融合、Query 改写（可选）、Rerank 重排、父切片回填、引用溯源 |
| **拍照识别** | 花卉植物 / 动物 / 物品 3 大领域、30 个细化分支；识花联动知识库；多图问答与病害诊断 |
| **AI Agent** | 模型自主调用识花、知识库问答、文档检索、系统状态等工具，并返回完整工具轨迹 |
| **评测与反馈** | 内置 20 题评测集；支持自定义题目与按分类评测；差评转评测候选题；输出命中率、相关性、忠实度、平均耗时 |
| **模型与存储** | DashScope（默认）/ OpenAI 兼容（DeepSeek、Kimi 等）/ Ollama 本地；MySQL / 本地内存双存储；密钥只从环境变量或本地 `.env` 读取 |
| **工程化** | 全链路 traceId、结构化日志、Actuator 健康/指标、限流、答案缓存、额度预算、中文 Swagger、JWT 登录鉴权（默认关闭，开启后初始密码随机生成，默认仅监听本机）、Spotless 格式化、JaCoCo 覆盖率、Testcontainers 集成测试 |

### 适合这些场景

- 个人或小团队的中文资料库：制度、手册、课程、项目文档，问一句就能找到依据。
- 垂直领域问答底座：把某个行业的资料按分类上传即可复用全部问答/评测能力（接入模板见 [docs/DOMAIN_PACK.md](docs/DOMAIN_PACK.md)，实操示例见 [docs/PMP_KB_GUIDE.md](docs/PMP_KB_GUIDE.md)）。
- 需要“过程可见”的复杂任务：任务流工作台拆解、自检修订，与可选的本地 Python / Shell 命令工具（默认关闭，不依赖 Docker，仅可信环境开启）。
- 二次开发：统一问答 SSE 接口、知识库、识别、多模态、Agent 与评测接口都有中文 Swagger 说明。

## 界面入口

| 入口 | 地址 | 说明 |
|---|---|---|
| 对话工作台（推荐） | <http://localhost:8080/> | 暖色、对话优先，日常提问用这个 |
| 任务流工作台 | <http://localhost:8080/task.html> | 写任务、持续思考、步骤时间线、最终答案，可选运行本地命令 |
| 开发者控制台 | <http://localhost:8080/console.html> | 资料管理、识花/识别、Agent、多模态、反馈与评测、系统状态 |
| Swagger 中文文档 | <http://localhost:8080/swagger-ui.html> | 在线查看与调试全部接口 |
| 轻量接口目录 | <http://localhost:8080/api-docs> | JSON 格式端点清单 |

## 配置说明

完整变量与说明见 [.env.example](.env.example)；本机启动与 Docker Compose 都会自动读取项目根目录 `.env`（环境变量优先级更高）。

| 变量 | 默认值 | 说明 |
|---|---|---|
| `DASHSCOPE_API_KEY` | 占位值 | 默认供应商百炼 API Key |
| `AI_PROVIDER` | `dashscope` | `dashscope` / `openai` / `ollama` |
| `AI_CHAT_MODEL` | `qwen-plus` | 文本问答模型 |
| `AI_VISION_MODEL` / `FLOWER_MODEL` | `qwen3-vl-plus` | 视觉识别模型 |
| `AI_EMBEDDING_MODEL` | `text-embedding-v3` | 向量模型（换模型需同步 `EMBEDDING_DIMENSIONS`） |
| `OPENAI_API_KEY` / `OPENAI_BASE_URL` | 空 / OpenAI 官方 | 切到 OpenAI 兼容端点（如 DeepSeek）时填写 |
| `OLLAMA_BASE_URL` | `http://localhost:11434` | 本地 Ollama 地址 |
| `QDRANT_HOST` / `QDRANT_PORT` | `localhost` / `6334` | Qdrant gRPC 地址 |
| `QDRANT_COLLECTION` | `pi_studio` | Qdrant 集合名 |
| `STORE_TYPE` | `auto` | `auto`（优先 MySQL，不可用降级内存）/ `mysql` / `memory` |
| `STORE_FALLBACK_MEMORY` | `true` | MySQL 不可用时是否允许临时降级内存；`false` 则启动失败 |
| `MYSQL_HOST` / `MYSQL_PORT` | `localhost` / `3306` | MySQL 地址 |
| `MYSQL_DATABASE` / `MYSQL_USERNAME` | `pi_studio` / `pi_studio` | 数据库名与账号 |
| `MYSQL_PASSWORD` | 无默认值 | 数据库密码，**只放本地 `.env` 或环境变量，不会写入日志或接口** |
| `SECURITY_ENABLED` / `SECURITY_STRICT` | `false` / `false` | 登录鉴权默认关闭（本机开箱即用）；对外部署设为 `true`，`STRICT=true` 时缺省/弱密码或开发密钥会拒绝启动（`prod` profile 自动开启鉴权与严格模式） |
| `SECURITY_PASSWORD` / `SECURITY_JWT_SECRET` | 空 / 空 | 留空时首次启动随机生成管理员密码并仅打印一次、JWT 使用进程级随机密钥；生产环境请显式配置 |
| `SECURITY_RESET_PASSWORD` | `false` | 已有用户时设为 `true`：按 `SECURITY_PASSWORD` 重置管理员密码（留空则重新随机生成） |
| `SERVER_ADDRESS` | `127.0.0.1` | 默认仅本机回环访问；容器/局域网/公网需显式设为 `0.0.0.0` |
| `CODE_TOOL_ENABLED` | `false` | 可选本地 Python 计算工具（非安全沙箱，仅可信环境开启） |
| `SHELL_TOOL_ENABLED` | `false` | 可选本地 Shell 命令工具（非安全沙箱，仅可信环境开启；含危险命令拦截/超时/临时目录） |
| `SHELL_TOOL_SHELL` | `auto` | `auto` 时 Windows 用 `cmd /c`、类 Unix 用 `sh -c`；可填 `bash`/`sh`/`cmd`/`powershell` |
| `DAILY_BUDGET_REQUESTS` / `BUDGET_ENFORCE` | `200` / `false` | 应用侧每日调用预算（估算）与超限是否拒绝 |

> 切换到 DeepSeek 等端点：`AI_PROVIDER=openai`、`OPENAI_API_KEY=sk-xxx`、`OPENAI_BASE_URL=https://api.deepseek.com`、`AI_CHAT_MODEL=deepseek-chat`。Rerank 与原生多模态识花为 DashScope 专有能力，其他供应商会自动降级。

## 文档导航

| 文档 | 内容 |
|---|---|
| [docs/USER_GUIDE.md](docs/USER_GUIDE.md) | 使用文档：功能点、使用方式、配置说明、优缺点与常见问题 |
| [docs/TECHNICAL.md](docs/TECHNICAL.md) | 技术文档：技术栈、实现思路、设计取舍与学习实践路径 |
| [docs/STARTUP.md](docs/STARTUP.md) | 本机 / IDEA / Docker 启动与常见问题 |
| [docs/MYSQL.md](docs/MYSQL.md) | MySQL 与内存双存储、完整建表 SQL、备份与排障 |
| [docs/ENGINEERING.md](docs/ENGINEERING.md) | traceId、额度统计、缓存、限流、鉴权等工程能力说明 |
| [docs/DOMAIN_PACK.md](docs/DOMAIN_PACK.md) | 垂直领域问答资料包接入模板 |
| [docs/PMP_KB_GUIDE.md](docs/PMP_KB_GUIDE.md) | 垂直领域知识库搭建实录（以 PMP 备考资料为例） |
| [docs/LIVE_SMOKE.md](docs/LIVE_SMOKE.md) | 真实 Key 端到端联调清单 |
| [docs/RELEASE.md](docs/RELEASE.md) | 发布前检查与首发物料建议 |
| [SECURITY.md](SECURITY.md) / [CONTRIBUTING.md](CONTRIBUTING.md) | 安全说明 / 贡献指南 |
| [README_EN.md](README_EN.md) | English README |

## 项目结构

```text
src/main/java/com/jrl/
├── controller/      统一问答、会话、反馈、评测、知识库、识别、Agent、多模态、系统就绪等接口
├── service/         问答编排、直接回答、识别、RAG、异步入库
├── deepthink/       深度思考任务流（拆解 → 检索 → 初稿 → 自检 → 修订）与可选本地 Python 计算
├── conversation/    会话模型与存储
├── feedback/ eval/  反馈闭环与质量评测
├── rag2/            混合检索、BM25、中文分词、父子切片、文档注册表
├── agent/           Agent 工具与轨迹
├── cache/           图片 / 答案 / 语义缓存
├── store/           KeyValueStore 抽象、MySQL 与本地内存实现
├── security/        JWT 鉴权与用户管理
└── config/          模型路由、Swagger、线程池、可观测性、启动自检
src/main/frontend/   index.html（对话工作台）、console.html（开发者控制台）
src/main/resources/  application.yml、db/schema.sql、eval/qa-eval-set.json
samples/             可直接上传体验的示例资料（制度流程 / 养护手册）
scripts/             e2e-qdrant.mjs、e2e-docs.mjs、e2e-full.mjs 等端到端脚本
docs/                启动、存储、工程化、领域包与发布文档
start.bat / start.sh 一键启动脚本（无需 Docker）
```

## 测试与验证

```bash
# 单元测试（默认 mock，不需要 API Key / Qdrant / MySQL）
# 同时执行 Spotless 格式校验，并在 target/site/jacoco/index.html 生成覆盖率报告
mvn test

# 一键格式化 Java 代码（Spotless + Palantir 风格）
mvn spotless:apply

# 真实 Qdrant + 真实模型端到端回归（需先启动应用与 Qdrant，会消耗模型额度）
node scripts/e2e-qdrant.mjs

# 用你自己的文档目录跑真实回归（目录下一级子目录名作为资料分类）
DOCS_DIR=./samples node scripts/e2e-docs.mjs

# 全功能回归（含拍照识别、多模态等，需指定测试图片）
TEST_IMAGE=/path/to/flower.jpg node scripts/e2e-full.mjs
```

- 当前共 **318 个自动化测试**；JaCoCo 行覆盖率约 **67.5%**、分支覆盖率约 **49.4%**（以本机最新报告为准）。
- **Testcontainers**：`MySqlPersistenceTest` 会用真实 MySQL 8.4 容器验证建表、KV 读写、TTL、重连持久化与账号 BCrypt 存储；本机没有 Docker 时自动跳过，GitHub Actions 的 ubuntu runner 会自动执行。
- 端到端脚本使用独立测试租户，结束后自动清理测试数据。真实 MySQL 契约测试在设置 `MYSQL_PASSWORD` 后运行 `mvn test -Dtest=KeyValueStoreContractTest`。

## 常见问题

**Q：没有 API Key 可以启动吗？**  
A：可以。打开页面后首屏会提示去 `.env` 填写 `DASHSCOPE_API_KEY`；也可以改用本地 Ollama（`AI_PROVIDER=ollama`）。没有 Qdrant 时「直接回答」仍然可用。

**Q：没有 MySQL 会怎样？**  
A：应用自动临时使用本地内存，并在启动日志打印醒目 WARN；重启后会话、账号、反馈等数据会丢失。配置以及持久化步骤见 [docs/MYSQL.md](docs/MYSQL.md)。

**Q：为什么查资料回答总说“根据已知信息无法回答”？**  
A：先确认 Qdrant 已启动、文档已上传成功（左下角「知识库资料」能看到文档），并检查「资料范围」是否选对了分类；也可以在控制台查看 `/actuator/health/storage` 与 `/rag/v2/status`。

**Q：Swagger 打开 404？**  
A：请访问 `http://localhost:8080/swagger-ui.html`。`63342` 是 IntelliJ IDEA 内置预览端口，不是本应用端口。

**Q：想接入自己的业务资料（制度、手册、课程等）需要改代码吗？**  
A：不需要。把资料按分类上传到知识库，在问答时勾选对应「资料范围」即可；再把自己的典型问题替换进评测集，就能量化回答质量。完整清单见 [docs/DOMAIN_PACK.md](docs/DOMAIN_PACK.md)，实操记录见 [docs/PMP_KB_GUIDE.md](docs/PMP_KB_GUIDE.md)。

**Q：项目使用的 Spring Boot / Spring AI 是什么版本？**  
A：当前构建基线为 Spring Boot 4.2.1 / Spring AI 2.1.1 / Spring AI Alibaba 2.1.0.1（JDK 21 LTS），均处于官方开源支持期内；v1.0.0 曾基于已停止维护的 Spring Boot 3.4，v1.0.1 起已完成升级。补丁与小版本更新由 Dependabot 持续跟踪，跨主版本升级手动评估。

**Q：会泄露我的 Key 或数据库密码吗？**  
A：密钥只从环境变量或本地 `.env` 读取；`.env` 已被 `.gitignore` 忽略；日志、健康检查与只读就绪接口只返回“是否已配置”，不返回密钥内容。

**Q：需要登录鉴权 / 忘了初始密码？**  
A：默认不开启鉴权（`SECURITY_ENABLED=false`），本机可直接使用。对外提供服务时设 `SECURITY_ENABLED=true`（或 `prod` profile）；此时不再内置 `admin123`，未设置 `SECURITY_PASSWORD` 时首次启动日志会打印一次 16 位随机管理员密码（账号 `admin`）；若日志已丢失，可设 `SECURITY_RESET_PASSWORD=true` 重启重置，或直接配置 `SECURITY_PASSWORD`。

**Q：怎样让局域网或公网访问？**  
A：服务默认只监听 `127.0.0.1`。对外提供访问时设 `SERVER_ADDRESS=0.0.0.0`，并使用 `SPRING_PROFILES_ACTIVE=prod`（强制严格模式，必须显式提供强 `SECURITY_PASSWORD` 与至少 32 字节的 `SECURITY_JWT_SECRET`），同时按需配置 `SECURITY_ALLOWED_ORIGINS`。

## 路线图

- [x] 对话工作台、统一问答、流式输出、引用溯源、会话记忆
- [x] 资料分类与问答资料范围选择
- [x] 深度思考任务流（拆解 / 检索 / 初稿 / 自检 / 修订）
- [x] 全模式真流式输出
- [x] 反馈与评测看板、差评转评测题
- [x] 拍照识别 30 个细分分支
- [x] 任务流可选本地代码计算工具（无需 Docker）
- [x] 独立任务流工作台页面 + 可选本地 Shell 命令工具（无需 Docker）
- [x] MySQL / 本地内存双存储与启动提醒
- [x] 发布前安全收口（CORS 白名单、严格模式、路径读取关闭、代理头信任开关）
- [x] 垂直领域资料包接入模板与 PMP 知识库实操示例
- [x] 升级 Spring Boot / Spring AI 至仍受支持的版本（Spring Boot 4.2 / Spring AI 2.1）
- [ ] 演示视频与更多场景截图

## 参与贡献

欢迎 Issue 和 PR：Bug 反馈请附启动日志、traceId 与复现步骤；提交前请运行 `mvn test`。详细约定见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## License

[MIT](LICENSE)