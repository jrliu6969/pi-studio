# MySQL 业务存储使用说明

PI Studio 的业务存储同时兼容 **MySQL** 与 **本地内存**：

- `STORE_TYPE=auto`（默认）：配置了 `MYSQL_PASSWORD` 且 MySQL 可用时使用 MySQL；否则**临时降级为本地内存**，并在启动日志打印醒目的 WARN 提醒（重启后会话、账号、反馈、文档元数据等会丢失）。
- `STORE_TYPE=mysql`：优先 MySQL；`STORE_FALLBACK_MEMORY=false` 时连接失败会直接启动失败（`application-prod.yml` 即为此模式）。
- `STORE_TYPE=memory`：始终使用本地内存，仅用于体验/开发。

当前存储模式可在启动自检日志与 `GET /actuator/health` 的 `storage` 项中查看（`backend=mysql|memory`、`durable=true|false`）。向量数据仍存放在 Qdrant。

> **密码安全**：数据库密码只从本地 `.env` 或环境变量 `MYSQL_PASSWORD` 读取，仓库、文档、日志、健康端点都不会包含或打印密码。

## 1. 数据库与账号准备

默认连接参数为 `localhost:3306`、数据库 `pi_studio`、账号 `pi_studio`，均可用环境变量覆盖。首次部署由有 `CREATE DATABASE` 权限的数据库管理员执行（脚本保存在 `src/main/resources/db/create_database.sql`）：

```sql
CREATE DATABASE IF NOT EXISTS pi_studio
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- 把 <YOUR_STRONG_PASSWORD> 替换为你自己的强密码（不要提交真实密码）
CREATE USER IF NOT EXISTS 'pi_studio'@'%' IDENTIFIED BY '<YOUR_STRONG_PASSWORD>';
GRANT ALL PRIVILEGES ON pi_studio.* TO 'pi_studio'@'%';
FLUSH PRIVILEGES;
```

如果使用已有的数据库或账号，只需设置 `MYSQL_HOST`、`MYSQL_PORT`、`MYSQL_DATABASE`、`MYSQL_USERNAME`、`MYSQL_PASSWORD`，无需改代码。

## 2. 建表 SQL（应用启动自动执行）

建表脚本保存在代码仓库 `src/main/resources/db/schema.sql`，应用启动时由 `MysqlKeyValueStore` 自动读取并幂等执行（`CREATE TABLE IF NOT EXISTS`），无需手工建表。完整 SQL 如下：

```sql
-- PI Studio 业务存储表结构（MySQL 8.x，InnoDB / utf8mb4）
CREATE TABLE IF NOT EXISTS kv_store (
    namespace   VARCHAR(128)  NOT NULL COMMENT '业务命名空间',
    k           VARCHAR(512)  NOT NULL COMMENT '业务键',
    v           LONGTEXT      NULL     COMMENT '业务值（JSON 或文本）',
    expire_at   BIGINT        NOT NULL DEFAULT 0 COMMENT '过期时间戳(ms)，0 表示永不过期',
    updated_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (namespace, k),
    KEY idx_kv_store_expire (expire_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PI Studio 业务键值存储表';
```

所有业务数据统一通过 `KeyValueStore` 抽象读写 `kv_store`，按 `namespace` 隔离：

| namespace | 数据内容 |
|---|---|
| `conversations` | 会话标题、消息、引用与深度思考步骤 |
| `users` | 用户账号（BCrypt 密码哈希、角色） |
| `feedback` | 用户点赞/点踩反馈 |
| `eval-report` | 最近一次质量评测报告 |
| `ai-usage` | 按日 AI 调用统计 |
| `rate-limit` | 限流窗口计数（带 TTL） |
| `jwt-revoked` | 已退出登录的 Token 黑名单（带 TTL） |
| `documents` / `document_hashes` | 文档元数据注册表与内容去重索引 |
| `bm25` | BM25 索引快照 |
| `agent_sessions` | Agent 会话记忆 |
| `rag-dedupe` | 高级 RAG 切片去重指纹 |

## 3. 环境变量配置

连接参数在 `src/main/resources/application.yml` 的 `app.store.*` 下配置，均可通过环境变量或项目根目录的 `.env` 覆盖（本机启动与 Docker Compose 都会自动读取 `.env`）：

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `STORE_TYPE` | `auto` | `auto`（优先 MySQL，不可用自动降级内存）/ `mysql`（优先 MySQL）/ `memory`（始终本地内存） |
| `STORE_FALLBACK_MEMORY` | `true` | MySQL 不可用/未配置时是否允许临时降级本地内存；设为 `false` 则启动失败 |
| `MYSQL_HOST` | `localhost` | MySQL 服务器地址 |
| `MYSQL_PORT` | `3306` | MySQL 端口 |
| `MYSQL_DATABASE` | `pi_studio` | 数据库名 |
| `MYSQL_USERNAME` | `pi_studio` | 数据库用户名 |
| `MYSQL_PASSWORD` | 无默认值 | **必须通过本地环境变量或 `.env` 注入，禁止写入代码/文档/提交仓库** |
| `MYSQL_MAX_POOL_SIZE` | `10` | HikariCP 最大连接数 |

启动方式（任选其一）：

```bash
# 方式 A：项目根目录 .env（推荐本机使用；.env 已在 .gitignore 中忽略）
cp .env.example .env
# 编辑 .env：填写 DASHSCOPE_API_KEY、MYSQL_PASSWORD 等（纯文本，不加引号）
mvn spring-boot:run

# 方式 B：终端环境变量
export JAVA_HOME=/path/to/jdk-21
export DASHSCOPE_API_KEY=sk-xxx
export MYSQL_PASSWORD='<YOUR_DB_PASSWORD>'   # 仅在本机终端 / .env 中设置（替换为你的密码）
mvn spring-boot:run

# 方式 C：IDEA Run/Debug Configurations → Environment variables 添加 MYSQL_PASSWORD
```

只想快速体验、暂时没有 MySQL：不设置 `MYSQL_PASSWORD` 直接启动即可，应用会自动使用本地内存并打印 WARN 提醒。

## 4. Docker Compose 说明

```bash
cp .env.example .env
# 至少填写 DASHSCOPE_API_KEY 与 MYSQL_PASSWORD（MySQL root 密码可选，默认仅用于本地容器）
docker compose up -d --build
```

Compose 会启动 `mysql`、`qdrant`、`app` 三个服务：`app` 等待 MySQL 健康检查通过后再启动，并默认使用 `STORE_TYPE=mysql`、`STORE_FALLBACK_MEMORY=false`，避免容器环境下静默降级到内存。MySQL/Qdrant 端口仅绑定 `127.0.0.1`。

## 5. 连接池与性能说明

- 使用 HikariCP 连接池（默认最大连接 10）
- JDBC URL 自动启用 UTF-8、`allowPublicKeyRetrieval=true`、`serverTimezone=Asia/Shanghai`
- 过期数据通过 `expire_at` 惰性清理，`idx_kv_store_expire` 索引加速；`increment` 遇到已过期计数键会清零后重新计数
- JWT 黑名单、限流窗口使用 TTL 自动过期，无需手工清理

## 6. 备份与排障

```bash
# 备份业务库（密码只从环境变量读取，不写在命令行历史中）
MYSQL_PWD="$MYSQL_PASSWORD" mysqldump -h "${MYSQL_HOST:-localhost}" -P "${MYSQL_PORT:-3306}" \
  -u "${MYSQL_USERNAME:-pi_studio}" "${MYSQL_DATABASE:-pi_studio}" > backup.sql
```

常见提示：

| 日志 / 错误 | 原因 | 处理 |
|---|---|---|
| `当前使用【本地内存存储】（原因：未配置环境变量 MYSQL_PASSWORD）` | 本地内存模式启动提醒 | 如需持久化，按第 1、3 节配置 MySQL |
| `MySQL 初始化失败（host:port/db）：...` 后降级内存 | MySQL 地址/端口/库名/账号/密码有误或网络不通 | 检查 `MYSQL_*` 环境变量与数据库是否已建库授权 |
| `Unknown database 'pi_studio'` | 尚未建库或账号无权限 | 让管理员执行第 1 节 SQL，或设置 `MYSQL_DATABASE` |
| `Access denied for user 'pi_studio'` | 账号密码不对或没有该库权限 | 核对 `MYSQL_USERNAME` / `MYSQL_PASSWORD`，执行第 1 节 `GRANT` |
| 连接超时 | 网络/防火墙/端口 | 检查 `MYSQL_HOST`、`MYSQL_PORT` 与安全组 |

## 7. 测试

- 单元测试与 Spring 上下文测试使用 `test` profile 的内存实现，不连接 MySQL，保证 CI 离线可跑
- 设置 `MYSQL_PASSWORD`（以及必要的 `MYSQL_HOST/DATABASE/USERNAME`）后运行
  `mvn test -Dtest=KeyValueStoreContractTest` 可对真实 MySQL 执行契约测试（使用随机命名空间并自动清理，包含 TTL 与过期后自增场景）
- 完整真实环境冒烟见 `scripts/e2e-qdrant.mjs`