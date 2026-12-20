# PI Studio 使用文档

> 面向**使用者与部署者**：告诉你这个项目能做什么、怎么用、配置怎么填、适合什么场景、有哪些局限。想了解内部实现与选型原因请看 [技术文档](TECHNICAL.md)；部署细节见 [STARTUP.md](STARTUP.md)。

## 1. 这是什么

PI Studio 是一个**开源、可自托管的中文 AI 问答与知识库工作台**。把 PDF / Word / Markdown 等资料放进知识库后，它会**带着出处**回答问题；资料不足时直接说明，而不是编造。除了聊天，它还内置了深度思考任务流、拍照识别、AI Agent 工具调用、反馈与质量评测。

一句话概括：**个人或小团队的中文资料问答底座，不是套壳聊天页面。**

适合谁：

- 想把手头资料（制度、手册、课程、项目文档）变成“能问、能引用”的问答库。
- 需要验证一个完整 RAG 产品形态的开发者（统一接口、SSE 流式、评测闭环、鉴权、限流、可观测性都已具备）。
- 需要私有化 / 本地运行，或想用 DeepSeek、Kimi、Ollama 等替代默认模型的用户。

## 2. 功能地图

| 模块 | 位置 / 入口 | 能力说明 |
|---|---|---|
| 对话工作台 | <http://localhost:8080/> | 多轮会话、流式输出与停止生成、Markdown 渲染、引用折叠、复制答案、点赞/点踩、会话重命名与删除 |
| 四种回答方式 | 输入框上方模式按钮 | 「直接回答」不查资料；「查资料回答」检索后带来源；「仔细查资料」混合检索 + 重排 + 长上下文；「深度思考」拆解 → 查资料 → 初稿 → 自检 → 修订 |
| 知识库 | 左下角「知识库资料」 | 上传 PDF / Word / TXT / MD / HTML；扫描件自动 OCR；异步入库；删除；内容去重；按分类管理与多选资料范围 |
| 任务流工作台 | <http://localhost:8080/task.html> | 复杂任务逐步推进，步骤时间线实时展示；支持停止生成、会话记忆；可选本机 Python / Shell 命令工具 |
| 开发者控制台 | <http://localhost:8080/console.html> | 资料管理、识花/识别、Agent、多模态、反馈与评测、系统状态、额度与缓存、接口文档 |
| 拍照识别 | 控制台 / `/flower`、`/recognition` 接口 | 花卉植物 / 动物 / 物品 3 大领域、30 个细化分支；识花可联动知识库追问 |
| 多模态问答 | 控制台 / `/multimodal` 接口 | 通用图片问答、多图对比、病害诊断、扫描件 OCR、花朵识别联动 RAG |
| AI Agent | 控制台 / `/agent` 接口 | 模型自主决定调用识花、知识库、文档检索、系统状态等工具，返回完整工具轨迹 |
| 评测与反馈 | 控制台「反馈与评测」 | 每条回答可点有用/不太准；差评可转为评测题；内置 20 题评测集，输出命中率、相关性、忠实度、平均耗时 |
| 模型与存储 | `.env` / 环境变量 | DashScope（默认）/ OpenAI 兼容端点（DeepSeek、Kimi 等）/ 本地 Ollama；MySQL 或本地内存双存储 |
| 安全与限流 | 配置开关 | 默认关闭登录鉴权、仅监听本机；开启后可登录、登出、管理用户；接口支持按 IP / 租户限流 |
| 接口文档 | `/swagger-ui.html`、`/api-docs` | 中文 Swagger 在线调试与轻量接口清单 |

## 3. 快速上手

### 3.1 准备

1. **JDK 21**（推荐 Temurin 21）+ **Maven 3.9+**（使用 Docker 时不需要）。
2. **模型 API Key**：默认使用阿里云百炼 DashScope，在 [百炼控制台](https://bailian.console.aliyun.com/) 创建 `DASHSCOPE_API_KEY`；也可以不填，先启动浏览界面，或改用本地 Ollama。
3. **Qdrant（可选，想用知识库 / 查资料才需要）**：

   ```bash
   docker run -d --name qdrant -p 6333:6333 -p 6334:6334 qdrant/qdrant:v1.18.3
   ```

   没有 Qdrant 也能启动和使用「直接回答」，上传与查资料会提示先启动 Qdrant。
4. **MySQL（可选）**：不配置时自动使用本地内存（重启数据丢失，启动日志会醒目提醒）；需要持久化时见 [MYSQL.md](MYSQL.md)。

### 3.2 启动（任选一种）

**方式 A：一键启动脚本（推荐首次体验）**

- Windows：双击根目录 `start.bat`
- macOS / Linux / Git Bash：`./start.sh`

脚本会检查 JDK 21、首次把 `.env.example` 复制为 `.env` 并启动，**服务就绪后自动打开默认浏览器**（不想自动打开：在启动前设 `OPEN_BROWSER=0`，Windows 先执行 `set OPEN_BROWSER=0`）。首次构建需要联网下载依赖，约 1–3 分钟。端口被占用时会提示换端口：`SERVER_PORT=18080 ./start.sh`（Windows 先 `set SERVER_PORT=18080` 再运行 `start.bat`）。

**方式 B：Docker 一行运行预构建镜像（不装 JDK）**

```bash
docker run -d --name pi-studio -p 127.0.0.1:8080:8080 \
  -e DASHSCOPE_API_KEY=sk-你的百炼Key \
  ghcr.io/jrliu6969/pi-studio:latest
```

**方式 C：Docker Compose（应用 + MySQL + Qdrant）**

```bash
cp .env.example .env
# 编辑 .env：至少填写 DASHSCOPE_API_KEY 与 MYSQL_PASSWORD
docker compose up -d --build
```

修改 `.env` 后执行 `docker compose up -d` 或 `docker restart pi-studio-app` 使其生效。

**方式 D：手动启动**

```bash
cp .env.example .env
# 编辑 .env，至少填写 DASHSCOPE_API_KEY
mvn spring-boot:run
# 或打包后运行：mvn clean package -DskipTests && java -jar target/pi-studio-1.0.0.jar
```

### 3.3 第一次打开

1. 浏览器访问 <http://localhost:8080/>。
2. 如果还没填 Key，首屏会出现「还差一步」配置卡片，提示去 `.env` 填写 `DASHSCOPE_API_KEY` 并重启；启动日志也会给出明确提示。
3. 填好 Key 重启后，先在输入框试一句「你好」验证模型链路（直接回答不需要 Qdrant）。
4. 想体验知识库：确认 Qdrant 已启动 → 左下角「知识库资料」→ 上传 `samples/制度流程/差旅报销.md`，分类填 `制度流程` → 输入框上方「资料范围」勾选 `制度流程` → 选「查资料回答」→ 问：`知识库里关于报销流程是怎么规定的？` → 展开「参考了 N 份资料」查看引用。

> 默认**不开启登录鉴权**（`SECURITY_ENABLED=false`），且服务只监听 `127.0.0.1`，本机开箱即用。需要对外提供服务时，请先看 §5.4 安全配置。

## 4. 功能使用指南

### 4.1 对话工作台

- **提问与流式回答**：输入问题回车发送，回答逐字流式输出；生成中可点停止，已生成内容会保留。
- **会话**：左侧列表管理历史会话，可重命名、删除；每个会话在服务端保存最近上下文（最多约 20 条消息），支持多轮追问。
- **四种模式**（输入框上方按钮，按需切换）：

  | 模式 | 适用场景 | 是否需 Qdrant | 说明 |
  |---|---|---|---|
  | 直接回答 | 常识问答、快速对话 | 否 | 不查知识库，仅模型 + 最近历史 |
  | 查资料回答（默认） | 基于已上传资料的问答 | 是 | 检索知识库后生成答案并附参考资料 |
  | 仔细查资料 | 资料多、问题复杂 | 是 | 向量 + 关键词混合检索、Rerank 重排、父子切片上下文 |
  | 深度思考 | 复杂分析、需要推理过程 | 是 | 拆解问题 → 查资料 → 初稿 → 自检（必要时修订），展示步骤时间线 |

- **资料范围**：输入框上方「资料范围」可多选分类，只在这些分类中检索；不选则检索当前租户全部资料。
- **引用**：回答下方可展开「参考了 N 份资料」，查看命中的原文片段与来源文件；RAG 2.0 答案中用【1】【2】标注对应编号。
- **回答反馈**：每条回答可点「有用」或「不太准」，反馈进入控制台统计；差评可在控制台转为评测候选题。
- **复制答案**：回答右上角可一键复制纯文本。

### 4.2 知识库

入口：工作台左下角「知识库资料」，或控制台「资料管理」。

- **支持格式**：PDF、Word（docx）、TXT、Markdown、HTML；单文件上限 10MB。
- **分类**：上传时填写分类（如「制度流程」「养护手册」），分类名用于「资料范围」过滤；控制台可按分类查看。
- **上传与解析**：提交后进入异步入库（解析 → 必要时 OCR → 切片 → 向量化 → 建立关键词索引），通常几秒到几十秒；控制台可看到文档列表与状态。
- **扫描件 PDF**：文本层为空时自动把页面渲染成图片交给视觉模型 OCR（单次最多 `OCR_MAX_PAGES` 页，默认 10；`PDF_RENDER_DPI` 默认 130）。
- **去重**：相同内容的切片不会重复向量化；可开启重复文档检测（`RAG2_DEDUPE=true`）拦截或提示重复上传。
- **删除**：支持单篇删除，会同步清理向量、关键词索引与文档登记信息。
- **注意**：上传、检索和向量化需要 Qdrant 在线；未启动 Qdrant 时会收到带启动命令的提示。

### 4.3 任务流工作台与本地工具

访问 <http://localhost:8080/task.html>（工作台左下角也有入口）：

1. 写下任务，例如「帮我分析这份资料里的报销规则并给出差旅建议」。
2. 页面按阶段展示：提出问题 → 拆解 → 查资料/调用工具 → 初稿 → 自检与修订 → 最终答案。
3. 支持停止生成；同一任务流保留会话记忆，可继续追问。
4. 需要时可在输入框上方选择「资料范围」。

**可选本地工具（默认关闭，非安全沙箱）**：

- 本地 Python 计算：`CODE_TOOL_ENABLED=true`（命令 `CODE_TOOL_PYTHON`，默认 `python`，超时 10s）。
- 本地 Shell 命令：`SHELL_TOOL_ENABLED=true`（`SHELL_TOOL_SHELL=auto` 时 Windows 用 `cmd /c`、类 Unix 用 `sh -c`；内置危险命令拦截、超时与输出截断）。
- **仅建议在可信的单机环境开启**；对外提供服务时请保持关闭。

### 4.4 拍照识别与多模态

- **识花**：控制台上传图片即可识别；也可调用 `POST /flower/upload`（multipart 字段 `file`，可选 `question`/`organId`）。识花结果按图片缓存，重复图片不重复消耗额度。
- **三大领域细分识别**：`GET /recognition/catalog` 查看目录（花卉植物 / 动物 / 物品，共 30 个分支）；`POST /recognition/{domain}` 或 `/{domain}/{branch}` 上传图片识别。
- **识花联动知识库**：先识花，再用识别出的花名到知识库检索养护/毒性等问题（多模态接口 `/multimodal/flower-rag`）。
- **通用多模态**：`/multimodal/image-chat`（单/多图问答）、`/multimodal/diagnose`（病害诊断，多图对比）、`/multimodal/scenes`（可选场景列表）。
- 原生视觉识花与 Rerank 是 DashScope 专有能力；切换 OpenAI 兼容端点或 Ollama 时相关能力会自动降级。

### 4.5 AI Agent

- 在控制台「Agent」面板或 `POST /agent/chat` 提问，模型会自行判断是否调用工具（识花、知识库问答、文档检索、系统状态等）。
- 返回结果包含最终答案与完整工具调用轨迹（工具名、参数、结果摘要、耗时），方便排查“它到底查了什么”。
- 支持流式接口 `POST /agent/chat/stream` 与会话历史查询；可通过 `AGENT_ENABLED=false` 关闭。

### 4.6 反馈与评测

入口：控制台「反馈与评测」。

- **反馈统计**：查看有用 / 不太准数量与比例、近期反馈列表。
- **评测**：内置 20 题中文评测集（`src/main/resources/eval/qa-eval-set.json`），一键运行后输出命中率、相关性、忠实度、平均耗时等指标；支持自定义题目、按分类评测（`categories`）。
- **差评转评测**：在控制台把差评问题加入评测候选题，一键补充进评测集，形成“真实问题 → 评测 → 改进”的闭环。
- 评测会真实调用模型并消耗额度，建议在调优或发布前运行。

### 4.7 控制台其他面板

- **接口文档**：在线查看接口清单与中文说明，或直接访问 `/swagger-ui.html` 调试。
- **系统状态**：展示存储后端（MySQL / 内存）、模型与 Key 状态、Qdrant 状态、鉴权模式等；对应只读接口 `GET /system/readiness`。
- **额度与缓存**：查看今日调用次数、估算 token、预算占比；查看答案/图片缓存命中统计，支持清空缓存与重置当日统计。

### 4.8 常用接口示例

所有接口返回统一结构 `{"code":200,"message":"...","data":...,"traceId":"..."}`（流式接口为 `text/event-stream`）。需要开启鉴权时先登录，并在请求头加 `Authorization: Bearer <token>`。

```bash
# 1) 同步问答（mode: basic / advanced / rag2 / deep，默认 advanced）
curl -s http://localhost:8080/chat/ask \
  -H 'Content-Type: application/json' \
  -d '{"question":"知识库里关于报销流程是怎么规定的？","mode":"advanced","organId":"default","categories":["制度流程"]}'

# 2) 流式问答（SSE 事件：meta / delta / references / step / done / error）
curl -N http://localhost:8080/chat/stream \
  -H 'Content-Type: application/json' \
  -d '{"question":"如何把一件复杂任务拆成可执行的步骤？","mode":"deep","organId":"default"}'

# 3) 上传文档到知识库（RAG 2.0）
curl -s -X POST http://localhost:8080/rag/v2/ingest \
  -F 'file=@samples/制度流程/差旅报销.md' \
  -F 'organId=default' \
  -F 'category=制度流程'

# 4) RAG 2.0 问答（带引用与阶段耗时）
curl -s http://localhost:8080/rag/v2/ask \
  -H 'Content-Type: application/json' \
  -d '{"question":"差旅住宿标准是多少？","organId":"default","categories":["制度流程"]}'

# 5) 拍照识花
curl -s -X POST http://localhost:8080/flower/upload \
  -F 'file=@/path/to/flower.jpg'

# 6) 开启鉴权后登录获取 Token
curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"你的密码"}'

# 7) 系统就绪与健康检查
curl -s http://localhost:8080/system/readiness
curl -s http://localhost:8080/actuator/health
```

> 更多参数与字段说明以 `/swagger-ui.html` 与 `/v3/api-docs` 为准。保留的旧接口（`/rag/*`、`/rag/advanced/*`）仍可使用，新开发建议统一用 `/chat/*` 与 `/rag/v2/*`。

## 5. 配置说明

所有配置都可以写在项目根目录 `.env`（本机启动与 Docker Compose 会自动读取），也可以直接设为环境变量（环境变量优先级更高）。完整清单与注释见 [.env.example](../.env.example)。

### 5.1 模型供应商

| 变量 | 默认 | 说明 |
|---|---|---|
| `AI_PROVIDER` | `dashscope` | `dashscope` / `openai` / `ollama` |
| `DASHSCOPE_API_KEY` | 占位值 | 默认供应商百炼 Key |
| `AI_CHAT_MODEL` | `qwen-plus` | 文本问答模型 |
| `AI_VISION_MODEL` / `FLOWER_MODEL` | `qwen3-vl-plus` | 视觉模型（识花、OCR、多图） |
| `AI_EMBEDDING_MODEL` | `text-embedding-v3` | 向量模型（切换需同步向量维度） |
| `OPENAI_API_KEY` / `OPENAI_BASE_URL` | 空 / OpenAI 官方 | OpenAI 兼容端点时填写 |
| `OLLAMA_BASE_URL` | `http://localhost:11434` | 本地 Ollama 地址 |
| `AI_RERANK_ENABLED` | `true` | RAG 2.0 重排（仅 DashScope 可用，其他自动降级） |

**切换到 DeepSeek 示例**：

```dotenv
AI_PROVIDER=openai
OPENAI_API_KEY=sk-xxx
OPENAI_BASE_URL=https://api.deepseek.com
AI_CHAT_MODEL=deepseek-chat
```

> 注意：切换到 OpenAI 兼容端点后，向量化仍使用 `${OPENAI_BASE_URL}` 上的 embedding 模型（默认 `text-embedding-3-small`）。如果该端点不提供 embedding（如部分第三方兼容服务），「查资料」类功能不可用，需改为指向支持 embedding 的端点或另行配置。

**切换到本地 Ollama 示例**：

```dotenv
AI_PROVIDER=ollama
OLLAMA_BASE_URL=http://localhost:11434
AI_CHAT_MODEL=qwen2.5
```

（注意：Rerank 与原生多模态识花为 DashScope 专有能力，切换其他供应商后会自动降级；知识库向量模型需在对应供应商下另行配置。）

### 5.2 向量库与存储

| 变量 | 默认 | 说明 |
|---|---|---|
| `QDRANT_HOST` / `QDRANT_PORT` | `localhost` / `6334` | Qdrant gRPC 地址 |
| `QDRANT_COLLECTION` | `pi_studio` | 集合名 |
| `STORE_TYPE` | `auto` | `auto` 优先 MySQL 不可用降级内存；`mysql` 强制 MySQL；`memory` 始终内存 |
| `STORE_FALLBACK_MEMORY` | `true` | MySQL 不可用时是否允许降级内存 |
| `MYSQL_HOST` / `MYSQL_PORT` | `localhost` / `3306` | MySQL 地址 |
| `MYSQL_DATABASE` / `MYSQL_USERNAME` | `pi_studio` / `pi_studio` | 库名与账号 |
| `MYSQL_PASSWORD` | 空 | 数据库密码；只放本地 `.env` / 环境变量 |

### 5.3 RAG 与任务流调优

| 变量 | 默认 | 说明 |
|---|---|---|
| `RAG2_QUERY_REWRITE` | `false` | Query 改写（多一次模型调用，省额度可关） |
| `RAG2_RERANK` | `true` | Rerank 重排 |
| `RAG2_PARENT_CHILD` | `true` | 命中子切片后回填父切片全文 |
| `RAG2_DEDUPE` | `false` | 重复文档拦截 |
| `RAG2_VECTOR_TOPK` / `RAG2_BM25_TOPK` / `RAG2_FUSE_TOPK` | `12` / `12` / `8` | 召回与融合条数 |
| `RAG2_SIM_THRESHOLD` | `0.35` | 向量相似度阈值 |
| `RAG2_CHILD_SIZE` / `RAG2_PARENT_SIZE` / `RAG2_OVERLAP` | `300` / `1200` / `60` | 父子切片长度与重叠 |
| `DEEP_THINK_MAX_STEPS` / `MAX_EVIDENCE` / `MAX_REVISION_ROUNDS` | `4` / `6` / `1` | 深度思考规模 |
| `OCR_MAX_PAGES` / `PDF_RENDER_DPI` | `10` / `130` | 扫描件 OCR 页数与清晰度 |
| `ANSWER_CACHE_TTL_MINUTES` | `5` | 答案缓存时间（分钟） |
| `SEMANTIC_CACHE_ENABLED` | `false` | 语义缓存（相近问法复用答案，有误判风险，默认关） |
| `DAILY_BUDGET_REQUESTS` / `DAILY_BUDGET_TOKENS` | `200` / `100000` | 应用侧每日预算 |
| `BUDGET_WARN_PERCENT` / `BUDGET_ENFORCE` | `70` / `false` | 预算预警比例 / 超限是否拒绝 |
| `CODE_TOOL_ENABLED` / `SHELL_TOOL_ENABLED` | `false` | 本地 Python / Shell 工具（仅可信环境开启） |

> 额度统计是**应用自己数的调用次数与估算 token**，不是百炼账户真实余额；真实用量以云厂商账单为准。

### 5.4 安全与对外访问

| 变量 | 默认 | 说明 |
|---|---|---|
| `SECURITY_ENABLED` | `false` | 设为 `true` 后白名单外接口需登录（Bearer Token） |
| `SECURITY_PASSWORD` | 空 | 留空时首次启动随机生成 16 位管理员密码，仅日志打印一次 |
| `SECURITY_JWT_SECRET` | 空 | 留空使用进程级随机密钥（重启后旧 Token 失效）；生产需至少 32 字节随机串 |
| `SECURITY_USER` | `admin` | 初始管理员用户名 |
| `SECURITY_STRICT` | `false` | 严格模式：要求显式提供强密码与 JWT 密钥，否则拒绝启动（`prod` profile 自动开启） |
| `SECURITY_RESET_PASSWORD` | `false` | 已有用户时设为 `true` 重启，按 `SECURITY_PASSWORD` 重置管理员密码（留空随机生成） |
| `SECURITY_TOKEN_HOURS` | `12` | 登录 Token 有效期 |
| `SECURITY_ALLOWED_ORIGINS` | 空 | 允许的跨域来源（逗号分隔）；留空仅 localhost / 127.0.0.1 |
| `SERVER_ADDRESS` | `127.0.0.1` | 对外访问需设 `0.0.0.0`（容器/Compose 已自动设置） |
| `RATE_LIMIT_TRUST_PROXY` | `false` | 是否信任 `X-Forwarded-For` 等代理头 |

**开启登录鉴权（本机）**：`.env` 设 `SECURITY_ENABLED=true`，可同时设 `SECURITY_PASSWORD=你的强密码`，重启后首次启动日志会打印初始账号与密码（未设密码时密码随机且仅打印一次）。工作台与任务页会自动弹出登录框，Token 存在浏览器本地，退出后立即失效。

**公网 / 生产部署建议**：

```dotenv
SPRING_PROFILES_ACTIVE=prod
SERVER_ADDRESS=0.0.0.0
SECURITY_PASSWORD=至少8位的强密码
SECURITY_JWT_SECRET=至少32字节的随机串
SECURITY_ALLOWED_ORIGINS=https://your-domain.example
```

`prod` profile 会自动开启鉴权与严格模式，并要求 MySQL 可用（不允许静默降级内存）。建议同时放在 HTTPS 反向代理之后。

## 6. 优缺点分析

### 6.1 优点

- **开箱即用**：不配 MySQL 自动降级内存、不配 Qdrant 也能对话、没 Key 也能打开界面看配置引导；一键脚本 + Docker 镜像 + Compose 三种方式覆盖不同用户。
- **答案有据可查**：引用可展开查看原文；RAG 2.0 用【1】【2】标注来源；资料分类范围可收窄检索；资料不足会明确说“无法回答”。
- **能力完整**：不只问答，还包含深度思考任务流、多模态识别、Agent 工具调用、评测与反馈闭环，接口统一且有中文 Swagger。
- **可控可调**：模型供应商可切换；RAG 2.0 各阶段可开关、可看阶段耗时；缓存、限流、预算、重排都有独立配置。
- **工程化扎实**：全链路 traceId、结构化日志、健康检查分组、优雅关闭、318 个自动化测试、Spotless 格式门禁、JaCoCo 覆盖率、CodeQL、CI/CD 与 GHCR 镜像齐全。
- **默认安全**：无硬编码密码/密钥；默认只监听本机；鉴权可一键开启且支持严格模式与登录页门禁。
- **易二次开发**：原生 HTML/JS 无构建、Spring Boot 单模块结构清晰、大多数服务支持可选依赖注入，便于修改与测试。

### 6.2 局限与注意事项

| 局限 | 影响 | 说明 / 应对 |
|---|---|---|
| 仍属单机定位 | 多实例部署时限流、缓存、BM25 索引不共享 | 小团队单实例足够；多实例需外置 Redis 等共享组件 |
| 内存存储为默认降级 | 不配置 MySQL 时重启丢失会话、账号、反馈、文档元数据 | 正式使用请按 [MYSQL.md](MYSQL.md) 配置 MySQL |
| 深度思考更慢更贵 | 一次提问会多次调用模型 | 日常问答用「查资料回答」；按需调小 `DEEP_THINK_MAX_*`；用预算开关控制 |
| 检索依赖文档质量 | 扫描件 OCR、表格/复杂 PDF 可能丢结构；资料不足会答不出 | 优先上传文字版原文件；按分类上传；用评测集量化效果并调整阈值/切片 |
| 非 DashScope 供应商能力有降级 | Rerank、原生识花等专有能力不可用 | 使用 DashScope 可获完整能力；切换前先用评测集对比 |
| 额度统计为应用侧估算 | 数字不是云厂商真实账单/余额 | 仅用于应用内预警；真实用量以控制台账单为准 |
| 本地 Python / Shell 工具非沙箱 | 开启后可执行本机命令 | 默认关闭，仅可信单机环境开启，不要对公网开放 |
| 前端为轻量原生实现 | 无多标签页同步、无移动端专门适配、无对话导出等 | 核心流程可用；如有需要可按现有接口自行扩展 |
| 模型输出存在不确定性 | 相同问题可能得到不同表述 | 已提供引用、反馈与评测闭环帮助持续改进；重要结论请核对引用原文 |

## 7. 适用场景与不适用场景

**适合**：

- 个人 / 小团队内部资料库（制度、手册、课程、项目文档）问答。
- 垂直领域知识库原型与验证（资料按分类上传即可复用全部能力，接入模板见 [DOMAIN_PACK.md](DOMAIN_PACK.md)）。
- 需要一个可观测、可评测、可二次开发的 RAG / 多模态 / Agent 教学与实验底座。

**暂时不适合**：

- 超大规模（百万级文档）高并发检索——需要更专业的检索与分布式架构。
- 强合规的多租户 SaaS——当前租户隔离靠 `organId` 字段与简单校验，不具备完整组织权限体系。
- 期望零配置直接用云端大模型能力而不提供任何 API Key 的场景（可改用本地 Ollama）。

## 8. 运维与排障

### 8.1 健康检查与状态

- `GET /actuator/health`：整体健康（含 `liveness` / `readiness` 分组，适合容器探针）。
- `GET /system/readiness`：启动自检与配置摘要（存储后端、Key 是否配置、Qdrant 状态等），不返回密钥。
- `GET /rag/v2/status`：RAG 2.0 索引状态；`GET /usage/status`、`GET /cache/stats`：额度与缓存状态。
- 首次启动日志包含「PI Studio 启动自检」与「现在可以做什么」清单，先看日志能解决大部分配置问题。

### 8.2 日志与排障

- 控制台日志带 `[traceId]`；文件日志在 `logs/pi-studio.log`（JSON 每行一条）与 `logs/error.log`（仅错误）。
- 接口响应头 `X-Trace-Id` 与响应体 `traceId` 可用来检索同一次请求的全部日志：`grep <traceId> logs/pi-studio.log`。
- 常见现象速查：

  | 现象 | 原因 / 处理 |
  |---|---|
  | 首屏出现“还差一步” | 未配置或填错 `DASHSCOPE_API_KEY`；修改 `.env` 后重启（Docker 需重建/重启容器） |
  | 问答报“尚未配置模型 API Key” | 同上；或当前供应商为 openai 但没配 `OPENAI_API_KEY` |
  | 上传/查资料报 Qdrant 未连接 | 启动 Qdrant：`docker run -d --name qdrant -p 6333:6333 -p 6334:6334 qdrant/qdrant:v1.18.3` |
  | 启动日志提示使用本地内存存储 | 未配置 `MYSQL_PASSWORD` 或 MySQL 连接失败；配置后重启即可持久化 |
  | 8080 端口被占用 | 换端口：`SERVER_PORT=18080 ./start.sh`，或先结束占用进程 |
  | 开启鉴权后不知道密码 | 看首次启动日志（仅打印一次）；或设 `SECURITY_RESET_PASSWORD=true` 重置 |
  | Swagger 打不开 | 请访问 `http://localhost:8080/swagger-ui.html`（`63342` 是 IDE 端口不是本应用） |
  | 回答总说“根据已知信息无法回答” | 确认文档已上传成功、分类与「资料范围」一致、Qdrant 在线、Key 有效 |
  | 模型提示无权限 / 模型不存在 | 到百炼控制台确认已开通对应模型，或在 `.env` 更换 `AI_CHAT_MODEL` / `FLOWER_MODEL` |

### 8.3 数据备份与升级

- **MySQL 备份**：备份 `pi_studio` 库即可（会话、账号、反馈、KV 状态、BM25 索引都在其中），例如 `mysqldump -u root -p pi_studio > backup.sql`。
- **Qdrant 备份**：备份容器卷或使用 Qdrant 快照功能；重建索引也可通过重新上传资料或调用 `/rag/v2/reindex`。
- **升级**：替换代码后重新 `mvn clean package` 或 `docker compose up -d --build`；数据库表在启动时自动创建/兼容，无需手工迁移脚本。
- 停止服务：`Ctrl+C` 或 `docker compose down`；应用已开启优雅关闭，会等待在途请求完成（最多 20 秒）。

## 9. 常见问题（FAQ）

**Q：可以完全不填 Key 吗？**  
可以。能启动并浏览界面，但所有模型相关功能（问答、识别、评测、入库向量化）都会给出明确的“未配置 Key”提示。也可以改用本地 Ollama 免 Key。

**Q：没有 Qdrant 能用哪些功能？**  
「直接回答」、会话管理、界面浏览、部分系统状态可用；上传文档、查资料回答、仔细查资料、深度思考、知识库相关能力需要 Qdrant。

**Q：可以换成 DeepSeek / Kimi / 本地模型吗？**  
可以。`AI_PROVIDER=openai` + 对应 `OPENAI_BASE_URL`、`OPENAI_API_KEY`、`AI_CHAT_MODEL`；本地模型用 `AI_PROVIDER=ollama`。Rerank 与原生多模态识花为 DashScope 专有能力，切换后自动降级。

**Q：对话内容会发送到哪里？**  
模型调用会发送到你在 `.env` 配置的模型供应商（默认阿里云百炼）；知识库向量与检索数据在你自己的 Qdrant；业务数据在你自己的 MySQL 或内存。应用到外部只发起模型调用请求，不上报其他数据。

**Q：为什么回答和资料对不上？**  
先确认上传成功且分类正确，再检查「资料范围」是否覆盖该分类；可开启「仔细查资料」提升召回与重排效果，或调整 `RAG2_SIM_THRESHOLD`。重要结论请展开引用核对原文。

**Q：数据会不会丢？**  
没有配置 MySQL 时会使用本地内存，重启即丢；配置 MySQL 后业务数据持久化（Qdrant 中的向量也需持久化存储卷/本地服务数据目录）。

**Q：怎么让局域网或公网访问？**  
设 `SERVER_ADDRESS=0.0.0.0`，同时务必开启鉴权（`SECURITY_ENABLED=true` 或 `SPRING_PROFILES_ACTIVE=prod`）并设置强密码与 JWT 密钥，建议通过 HTTPS 反向代理暴露。

**Q：演示 GIF / 截图是真实模型输出吗？**  
不是。仓库里的演示 GIF 与带引用截图使用示例数据渲染，用于展示界面效果；配置你自己的 Key 后输出以真实模型为准。

## 10. 相关文档

| 文档 | 内容 |
|---|---|
| [README.md](../README.md) | 项目总览与亮点 |
| [TECHNICAL.md](TECHNICAL.md) | 技术栈、实现思路、设计取舍与学习路径 |
| [STARTUP.md](STARTUP.md) | 本机 / IDEA / Docker 启动与常见问题 |
| [MYSQL.md](MYSQL.md) | MySQL 建库授权、双存储与排障 |
| [ENGINEERING.md](ENGINEERING.md) | traceId、额度、缓存、限流、鉴权等工程能力 |
| [DOMAIN_PACK.md](DOMAIN_PACK.md) / [PMP_KB_GUIDE.md](PMP_KB_GUIDE.md) | 垂直领域资料包接入模板与实操示例 |
| [LIVE_SMOKE.md](LIVE_SMOKE.md) | 真实 Key 端到端联调清单 |
| [SECURITY.md](../SECURITY.md) | 安全策略与漏洞报告 |
| [CHANGELOG.md](../CHANGELOG.md) | 版本变更记录 |
