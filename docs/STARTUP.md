# PI Studio 启动说明

## 0. 前置条件

- **JDK 21（LTS）**：`File → Project Structure → Project SDK` 选 21，`Project language level` 选 21；
  `Settings → Build Tools → Maven → Runner → JRE` 也选 21（否则 Maven 若用旧 JDK 编译会报 `release 21 not supported`）。
- Maven 3.6+（项目已在 `pom.xml` 设 `java.version=21`）。
- 可选：Qdrant（默认 `localhost:6334`，离线不影响启动，仅查资料/知识库相关功能不可用）。
  可用 `docker run -d --name qdrant -p 6333:6333 -p 6334:6334 qdrant/qdrant:v1.18.3`，或直接下载 Qdrant 单机可执行文件；
  建议使用与 Java 客户端兼容的 1.18.x 版本（上方镜像即 `v1.18.3`）。
- 可选：MySQL 8.x（默认连接 `localhost:3306/pi_studio`，账号 `pi_studio`）。不配置时自动临时使用本地内存并在启动日志 WARN 提醒，详见 [MYSQL.md](MYSQL.md)。

## 1. 启动方式

### 方式 0：一键启动脚本（推荐首次使用）

- Windows：双击根目录 `start.bat`
- macOS / Linux / Git Bash：`./start.sh`

脚本会检查 JDK 21、首次自动从 `.env.example` 创建 `.env` 并启动应用；服务就绪后会自动打开默认浏览器访问 `http://localhost:8080/`。首次构建会联网下载依赖（约 1–3 分钟）。不需要自动打开浏览器时，在启动前设 `OPEN_BROWSER=0`（Windows 先执行 `set OPEN_BROWSER=0` 再运行 `start.bat`）。在 `.env` 中填写 `DASHSCOPE_API_KEY` 保存后重新运行脚本即可问答；未填写也能启动，首屏会显示“还差一步”的配置卡片。

- Windows 可用记事本打开 `.env`（它是无扩展名的文本文件）填写 Key。
- 端口被占用时脚本会直接提示：macOS / Linux / Git Bash 用 `SERVER_PORT=18080 ./start.sh` 换端口；Windows 先执行 `set SERVER_PORT=18080` 再运行 `start.bat`。
- 方式一只启动应用，不包含 Qdrant；上传文档与查资料还需启动 Qdrant（命令见第 0 节），仅浏览界面和「直接回答」不需要。

> 默认不开启登录鉴权（`SECURITY_ENABLED=false`），本机打开页面即可使用；服务默认只监听 `127.0.0.1`。对外提供服务前请设 `SECURITY_ENABLED=true`（首次启动日志会打印 `初始管理员账号：admin` 与随机 `初始密码`，仅打印一次），并可在 `.env` 设置 `SECURITY_PASSWORD` 使用固定密码；公网部署建议直接用 `SPRING_PROFILES_ACTIVE=prod`。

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

Compose 修改 `.env` 后需重启生效：在项目根目录执行 `docker compose up -d`（或 `docker restart pi-studio-app`）。

## 2. 常用配置（环境变量）

| 目的 | 变量 |
|---|---|
| 切换模型供应商 | `AI_PROVIDER=dashscope|openai|ollama`；OpenAI 兼容端点配 `OPENAI_API_KEY`、`OPENAI_BASE_URL`、`AI_CHAT_MODEL`；Ollama 配 `OLLAMA_BASE_URL` |
| 切换模型 | `AI_CHAT_MODEL`、`AI_VISION_MODEL`、`FLOWER_MODEL`、`AI_EMBEDDING_MODEL`（换 embedding 模型需同步调整 `EMBEDDING_DIMENSIONS`） |
| 识花模型无权限 | 把 `FLOWER_MODEL` 改成账号有权限的视觉模型（如 `qwen3-vl-max`） |
| 向量库地址 | `QDRANT_HOST`、`QDRANT_PORT`、`QDRANT_COLLECTION` |
| 业务存储 | `STORE_TYPE=auto|mysql|memory`、`STORE_FALLBACK_MEMORY=true|false`、`MYSQL_*`（见 [MYSQL.md](MYSQL.md)） |
| 开启登录鉴权 | `SECURITY_ENABLED=true`（默认关闭，本机开箱即用）；留空 `SECURITY_PASSWORD` 时首次启动日志打印随机管理员密码，`SECURITY_JWT_SECRET` 留空则进程级随机密钥；公网部署用 `SPRING_PROFILES_ACTIVE=prod`（自动开启鉴权与严格模式，需显式强密码与 ≥32 字节密钥） |
| 重置管理员密码 | 已有用户时设 `SECURITY_RESET_PASSWORD=true` 重启：按 `SECURITY_PASSWORD` 重置（留空则随机生成并打印一次），完成后关闭该开关 |
| 监听地址 | 默认 `127.0.0.1`；容器/局域网/公网访问设 `SERVER_ADDRESS=0.0.0.0` |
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
curl http://localhost:8080/api/auth/status        # 鉴权模式（默认 PERMISSIVE 放行；开启后为 ENFORCED）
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
- **Qdrant 连接 refused**：属预期降级。启动时先做端口探测，离线只打印一行中文 WARN（附 `docker run` 启动命令），不再刷整段 ERROR 堆栈；识花、「直接回答」等功能正常；需要知识库时启动 Qdrant 即可。
- **端口 8080 已被占用**：`start.sh` / `start.bat` 会直接提示；可换端口（`SERVER_PORT=18080 ./start.sh`，Windows 先 `set SERVER_PORT=18080` 再运行 `start.bat`）或关闭占用端口的进程。
- **问答/上传提示“尚未配置模型 API Key”**：说明 `.env` 的 `DASHSCOPE_API_KEY` 未填、仍是占位值或 Key 无效；填写/检查后重启应用（Docker Compose 执行 `docker compose up -d`）。工作台会同时高亮首屏的配置卡片。
- **启动后想知道还缺什么**：查看日志末尾的“现在可以做什么”摘要，会列出访问地址与模型 Key、Qdrant、业务存储的就绪状态。
- **识花返回 401/403**：`DASHSCOPE_API_KEY` 未填或无该模型权限；换 `FLOWER_MODEL` 或到百炼控制台开通。
- **打开页面要求登录 / 忘了初始密码**：说明已开启鉴权（`SECURITY_ENABLED=true` 或 `prod` profile）。首次启动时控制台会打印 `初始管理员账号：admin` 与随机 `初始密码`；未配置 `SECURITY_PASSWORD` 时每次空库首次启动都会生成。已有用户忘记密码时，设 `SECURITY_RESET_PASSWORD=true` 重启即可重置（会再次打印新随机密码）。
- **浏览器能访问但局域网其他机器打不开**：默认仅监听 `127.0.0.1`，对外提供访问请设 `SERVER_ADDRESS=0.0.0.0` 并同时开启鉴权（公网用 `SPRING_PROFILES_ACTIVE=prod`）。
- **日志中文乱码**：确认 JVM 参数含 `-Dfile.encoding=UTF-8`。