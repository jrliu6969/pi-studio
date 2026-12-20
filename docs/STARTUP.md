# PI Studio 启动说明

## 0. 前置条件

- **JDK 21（LTS）**：`File → Project Structure → Project SDK` 选 21，`Project language level` 选 21；
  `Settings → Build Tools → Maven → Runner → JRE` 也选 21（否则 Maven 若用旧 JDK 编译会报 `release 21 not supported`）。
- Maven 3.6+（项目已在 `pom.xml` 设 `java.version=21`）。
- 可选：Qdrant（默认 `localhost:6334`，离线不影响启动，仅查资料/知识库相关功能不可用）。
  可用 `docker run -d --name qdrant -p 6333:6333 -p 6334:6334 qdrant/qdrant:v1.13.4`，或直接下载 Qdrant 单机可执行文件；
  建议使用与 Java 客户端兼容的 1.13.x 版本。
- 可选：MySQL 8.x（默认连接 `localhost:3306/pi_studio`，账号 `pi_studio`）。不配置时自动临时使用本地内存并在启动日志 WARN 提醒，详见 [MYSQL.md](MYSQL.md)。

## 1. 启动方式

### 方式 0：一键启动脚本（推荐首次使用）

- Windows：双击根目录 `start.bat`
- macOS / Linux / Git Bash：`./start.sh`

脚本会检查 JDK 21、首次自动从 `.env.example` 创建 `.env` 并启动应用。拿到 API Key 后填入 `.env` 重新运行即可问答；未填写时页面也会在首屏给出配置提示。

### 方式 A：项目根目录 `.env`（手动）

```bash
cp .env.example .env
# 编辑 .env：至少填写 DASHSCOPE_API_KEY；需要 MySQL 持久化时再填 MYSQL_PASSWORD
mvn spring-boot:run
```

本机 `mvn spring-boot:run` / `java -jar` 与 Docker Compose 都会自动读取项目根目录的 `.env`（环境变量优先级更高）。`.env` 已在 `.gitignore` 中忽略，**不要提交**。

### 方式 B：IDEA 环境变量

在 `Run/Debug Configurations → Environment variables` 中添加：

```text
DASHSCOPE_API_KEY=<YOUR_DASHSCOPE_API_KEY>
# 可选：MySQL 持久化（不要把密码写进已提交的文件或共享配置）
MYSQL_HOST=localhost
MYSQL_PORT=3306
MYSQL_DATABASE=pi_studio
MYSQL_USERNAME=pi_studio
MYSQL_PASSWORD=<YOUR_DB_PASSWORD>
```

不需要为每个参数都配 VM options，`application.yml` 已有合理默认值。

### 方式 C：打包运行 / Docker Compose

```bash
# 打包并用 java 启动（JDK 21；jar 名由 pom 版本决定，可用通配符）
mvn clean package -DskipTests
java -jar target/pi-studio-*.jar

# 或 Docker Compose（应用 + MySQL + Qdrant）
cp .env.example .env   # 填写 DASHSCOPE_API_KEY 与 MYSQL_PASSWORD
docker compose up -d --build
```

## 2. 常用配置（环境变量）

| 目的 | 变量 |
|---|---|
| 切换模型供应商 | `AI_PROVIDER=dashscope|openai|ollama`；OpenAI 兼容端点配 `OPENAI_API_KEY`、`OPENAI_BASE_URL`、`AI_CHAT_MODEL`；Ollama 配 `OLLAMA_BASE_URL` |
| 切换模型 | `AI_CHAT_MODEL`、`AI_VISION_MODEL`、`FLOWER_MODEL`、`AI_EMBEDDING_MODEL`（换 embedding 模型需同步调整 `EMBEDDING_DIMENSIONS`） |
| 识花模型无权限 | 把 `FLOWER_MODEL` 改成账号有权限的视觉模型（如 `qwen3-vl-max`） |
| 向量库地址 | `QDRANT_HOST`、`QDRANT_PORT`、`QDRANT_COLLECTION` |
| 业务存储 | `STORE_TYPE=auto|mysql|memory`、`STORE_FALLBACK_MEMORY=true|false`、`MYSQL_*`（见 [MYSQL.md](MYSQL.md)） |
| 开启强制鉴权 | `SECURITY_ENABLED=true`，并设置自己的 `SECURITY_PASSWORD` 与 `SECURITY_JWT_SECRET`（至少 32 字节）；公网部署用 `SPRING_PROFILES_ACTIVE=prod` |
| 额度提醒/硬停 | `BUDGET_ENFORCE=false` 只提醒；`true` 超预算拒绝调用 |
| 省模型调用 | `SEMANTIC_CACHE_ENABLED=true`（问法相近复用答案，默认关，仅单轮生效） |
| 本地代码工具 | `CODE_TOOL_ENABLED=true`（可选，默认关闭；非安全沙箱，仅可信环境开启，不依赖 Docker） |
| 本地 Shell 命令工具 | `SHELL_TOOL_ENABLED=true`（可选，默认关闭；非安全沙箱，仅可信环境开启；含危险命令拦截、超时、独立临时目录、输出截断）；`SHELL_TOOL_SHELL=auto` 时 Windows 用 `cmd /c`、类 Unix 用 `sh -c`，可填 `bash`/`sh`/`cmd`/`powershell` |
| 拒绝重复文档入库 | `RAG2_DEDUPE=true`（默认 false 只登记不拦截） |
| 深度思考修订轮数 | `DEEP_THINK_MAX_REVISION_ROUNDS=1` |

完整变量见 `.env.example` 与 `src/main/resources/application.yml`。

## 3. 启动后自检

```bash
curl http://localhost:8080/actuator/health        # 组件健康（含 storage 项显示 mysql/memory）
curl http://localhost:8080/api-docs               # 全部接口清单
curl http://localhost:8080/api/auth/status        # 鉴权模式（默认 PERMISSIVE 放行）
curl http://localhost:8080/flower/health          # 基础健康
```

- 工作台：<http://localhost:8080/>
- 任务流工作台：<http://localhost:8080/task.html>
- 开发者控制台：<http://localhost:8080/console.html>
- Swagger：<http://localhost:8080/swagger-ui.html>

前端页面直接部署在应用内，无需单独起前端服务；如果直接用浏览器打开 `src/main/frontend/index.html`，右上角 API 地址填 `http://localhost:8080`。

## 4. 常见问题

- **启动报 `release 21 not supported`**：Maven Runner 的 JRE 低于 21，见第 0 节。
- **启动日志出现 WARN【本地内存存储】**：未配置 `MYSQL_PASSWORD` 或 MySQL 不可用，应用已自动降级到内存，重启后数据会丢失；需要持久化请按 [MYSQL.md](MYSQL.md) 配置。
- **Qdrant 连接 refused**：属预期降级，后台异步初始化失败仅告警，识花、「直接回答」等功能正常；检查 `QDRANT_HOST/PORT` 或启动 Qdrant。
- **识花返回 401/403**：`DASHSCOPE_API_KEY` 未填或无该模型权限；换 `FLOWER_MODEL` 或到百炼控制台开通。
- **接口突然要登录**：说明 `SECURITY_ENABLED=true` 了；先 `POST /api/auth/login` 拿 Token，后续请求带 `Authorization: Bearer <token>`。
- **日志中文乱码**：确认 JVM 参数含 `-Dfile.encoding=UTF-8`。