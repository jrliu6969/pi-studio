# PI Studio 工程化使用说明

本文件对应工程化批次 A/B/C 的交付物，说明如何用起来。

## 1. 全链路 traceId（A1）

- 每个请求由 `TraceIdFilter` 生成或从请求头 `X-Trace-Id` 透传一个 16 位链路 id。
- 日志格式带 `[traceId]`，同一请求的所有日志可用它串起来；识花的异步线程已显式传递。
- 响应体 `Result` 与响应头都带 `traceId`，前端可直接展示。
- 排障示例：`grep <traceId> logs/app.log`。

## 2. 应用侧额度统计（A2）

端点：

- `GET /usage/today`：今日调用次数、估算 token、按类型分布（VISION/CHAT/EMBEDDING/RERANK）、失败数、预算占比。
- `GET /usage/status`：同上，前端用它渲染额度进度环。
- `DELETE /usage/reset`：重置今日计数。

配置（application.yml 或环境变量）：

| 变量 | 默认 | 含义 |
|---|---|---|
| `DAILY_BUDGET_REQUESTS` | 200 | 每日预算调用次数 |
| `DAILY_BUDGET_TOKENS` | 100000 | 每日估算 token 预算 |
| `BUDGET_WARN_PERCENT` | 70 | 达到该百分比告警 |
| `BUDGET_ENFORCE` | false | 超预算是否强制拒绝（默认只提醒） |

**边界（务必理解）**：这是应用自己数的调用次数 + 字符估算的 token，**读不到百炼账户的真实余额/真实用量**。要做到"免费额度用到 70% 提醒"，请把 `DAILY_BUDGET_REQUESTS` 设成你实际免费额度对应的次数。真实用量以阿里云账单为准。

## 3. 缓存（A3）

- `GET /cache/stats`：答案缓存命中率、识花图片缓存条目数。
- `DELETE /cache/clear`：清空全部缓存。
- 答案缓存 TTL 由 `ANSWER_CACHE_TTL_MINUTES`（默认 5）控制；失败/兜底答案不入缓存。
- 文档切片按内容哈希跨上传去重，避免重复 embedding 消耗。

## 4. 租户限流（B1）

- `/rag/ask` 已启用 `@RateLimit(byTenant=true)`：同一 `organId` 共享 60 秒 30 次的配额，不区分来源 IP。
- 租户从请求头 `X-Organ-Id` 或参数 `organId` 提取，缺失归为 `anonymous`。
- 超限返回 HTTP 429 + `Result{code:429}`。

## 5. 指标与启动自检（B2/B3）

- Micrometer 指标：`flower.cache.entries`、`flower.circuit.open`、`flower.failures.consecutive`、`ai.usage.requests.today`、`ai.usage.percent.today`、`ai.usage.failures.today`，均可从 `/actuator/metrics` 读取。
- 启动时 `StartupSelfCheck` 打印供应商/模型/Rerank 摘要与缺 Key 警告；配置异常不阻塞启动。
- 已开启 `server.shutdown=graceful`，部署时等待在途请求完成。

## 6. 接口目录（C4 降级方案）

- `GET /api-docs` 返回结构化接口清单（按标签分组），前端"接口文档"面板据此渲染，不依赖 Swagger 可用性。
- 同时集成 springdoc-openapi 3.x 提供 `/swagger-ui.html` 与 `/v3/api-docs` 在线调试（需在依赖管理中对齐 swagger-annotations 3.0.0，否则旧版注解会覆盖导致文档接口 500）。

## 7. Docker / CI（C1/C2/C3）

```bash
# 本地一键起（应用 + MySQL + Qdrant）
cp .env.example .env   # 填入 DASHSCOPE_API_KEY 与 MYSQL_PASSWORD
docker compose up -d --build
curl http://localhost:8080/actuator/health
```

- `Dockerfile`：多阶段构建，构建阶段用 `maven:3.9-eclipse-temurin-21`（temurin 镜像不含 Maven），运行用 JRE 21，非 root 用户。
- `.github/workflows/ci.yml`：push/PR 时用 JDK 21 跑 `mvn clean test`（自动排除 integration 组），并校验字节码为 major 65，失败上传测试报告。CI 同时执行 Spotless 格式校验与 JaCoCo 覆盖率报告生成。
- **代码质量工具链**：Spotless（Palantir Java Format，绑定 `validate` 阶段，`mvn spotless:apply` 一键格式化）；JaCoCo（`mvn test` 后报告在 `target/site/jacoco/index.html`）；Testcontainers（`MySqlPersistenceTest` 使用真实 MySQL 8.4 容器验证持久化，无 Docker 自动跳过）。
- 注意：`maven:3.9-eclipse-temurin-21` / `eclipse-temurin:21-*` 镜像需能访问 Docker Hub；离线环境请改用内网基础镜像。

## 8. 压测基线（C5）

```bash
BASE_URL=http://localhost:8080 CONCURRENCY=5 ROUNDS=20 ./docs/loadtest.sh
```

脚本只用 curl + date + awk，默认打 `/flower/health`（无需 API Key、不消耗模型额度）；并发子进程通过临时文件汇总结果，输出成功率、吞吐与单请求耗时。
注意 `/actuator/health` 在未配置真实 DashScope Key 时会因 `dashScope` 指示灯 DOWN 而返回 503（分组探针 liveness/readiness 仍正常），所以压测默认不用它；要测识花/问答请自换 `PATH_UNDER_TEST` 并自备参数——那会消耗真实额度。

**基线记录**（请按实际机器填写）：

| 日期 | 环境 | 并发 | 总请求 | 吞吐(req/s) | 备注 |
|---|---|---|---|---|---|
| 2026-12-17 | Windows 10 / JDK25（历史记录）/ Spring Boot 内置 Tomcat | 5 | 100 | 27.31 | `/flower/health`，平均 3ms、最大 6ms，成功 100/100；未消耗 AI 额度 |

## 9. Spring Security 登录鉴权（默认关闭，可一键开启）

引入 `spring-boot-starter-security` 与 BCrypt 密码加密。默认 `app.security.enabled=false`（所有接口放行，本机开箱即用）；
显式设置 `SECURITY_ENABLED=true` 或启用 `prod` profile 后，白名单外接口必须携带有效 Bearer Token。
无论是否开启鉴权，仓库都不再包含硬编码默认凭证。

**接口**

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/auth/login` | `{"username":"admin","password":"<初始密码>"}` → 返回 `token/tokenType/expiresIn/username/roles/securityEnabled` |
| GET | `/api/auth/me` | 当前用户；未登录返回业务码 401（HTTP 仍 200） |
| POST | `/api/auth/logout` | 将当前 Token 加入黑名单（退出状态随存储持久化），立即失效 |
| GET | `/api/auth/status` | 模式（PERMISSIVE / ENFORCED）、是否登录、当前用户；始终公开 |

**默认策略**

- **无硬编码口令/密钥**：仓库中不再有 `admin123` 与固定 JWT 开发密钥。
  - 未配置 `SECURITY_PASSWORD`：首次启动随机生成 16 位管理员密码，仅在启动日志打印一次。
  - 未配置 `SECURITY_JWT_SECRET`：进程启动随机生成签名密钥（重启后已签发 Token 失效）；多实例/需要跨重启保持登录时必须显式配置。
  - 已有用户忘记密码：设置 `SECURITY_RESET_PASSWORD=true` 重启，按 `SECURITY_PASSWORD` 重置（留空则重新随机生成并打印一次）。
- **不再内置弱账号**：默认只创建管理员账号，不再创建 `viewer/viewer123`；账号保存在 `UserStore`（MySQL 持久化 / 内存降级），密码 BCrypt 哈希，新建用户密码至少 8 位。
- **默认只监听本机**：`server.address=127.0.0.1`；容器、局域网或公网访问需显式设置 `SERVER_ADDRESS=0.0.0.0`。
- **严格模式**：`SECURITY_STRICT=true`（`prod` profile 默认开启）时，缺省/弱 `SECURITY_PASSWORD` 或未配置/弱 `SECURITY_JWT_SECRET` 会直接拒绝启动。

**生产配置示例**

```bash
SPRING_PROFILES_ACTIVE=prod
SERVER_ADDRESS=0.0.0.0
SECURITY_PASSWORD=你的强密码
SECURITY_JWT_SECRET=至少32字节的随机密钥
SECURITY_ALLOWED_ORIGINS=https://your-front.example
SECURITY_TOKEN_HOURS=12
```

开启后，白名单外所有接口要求请求头 `Authorization: Bearer <token>`；
无 Token / Token 无效 / 过期 / 已退出，统一返回 HTTP 401 + `Result{code:401}`（与既有响应契约一致，带 traceId）。
白名单：`/api/auth/login`、`/api/auth/status`、`/actuator/health`、`/actuator/info`、`/flower/health`、`/api-docs`、静态页面（`/`、`index.html`、`task.html`、`console.html` 与 `/js/**` 等）、所有 OPTIONS 预检。

**实现要点**

- JWT 用 JDK 自带 HMAC-SHA256 手写实现（`JwtTokenService`），零第三方依赖、离线可构建；声明含 `sub/iat/jti/exp/roles`。
- `JwtAuthenticationFilter` 不在类上标 `@Component`，由 `SecurityConfig` 手动 new 并加入过滤链，避免被容器重复注册执行两次。
- 放行模式下有效 Token 会识别出当前用户供前端展示，无效 Token 静默忽略、绝不阻断业务；强制模式下无效 Token 立即 401。
- 会话策略 `STATELESS`、CSRF 关闭（无状态 Bearer Token 场景）；CORS 默认仅允许 localhost / 127.0.0.1，可用 `SECURITY_ALLOWED_ORIGINS` 显式扩展。
- 前端登录门禁：`index.html` / `task.html` 共用 `/js/auth.js`，未登录时弹出登录框，Token 存 localStorage 并自动注入所有 fetch / 流式请求；遇到 401 自动清理并重新弹出登录框；`console.html` 仍保留独立「登录鉴权」面板。

